import { useRef, useState, type ChangeEvent } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { useApplyImport } from '@/features/admin/imports';
import { ApiError } from '@/lib/api/errors';
import type { SettingsImportRow, TransferKind } from '../api';
import { useExportSettings, usePreviewSettingsImport } from '../hooks';
import { IMPORT_TARGET_LABEL, TRANSFER_KIND_LABEL } from '../labels';
import { alert, button, field, label, muted, notice, sectionTitle, text } from '../styles';

const KINDS: TransferKind[] = ['templates', 'lists', 'settings'];
const ROW_KIND_LABEL = { ADD: '추가', CHANGE: '변경', SAME: '그대로', MISSING: '이번 파일에 없음', ERROR: '오류' } as const;

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
}

/** 받은 파일을 브라우저에서 내려받게 한다 */
function saveFile(blob: Blob, fileName: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  a.click();
  URL.revokeObjectURL(url);
}

/** 내보내기·가져오기 탭: 종류를 골라 파일로 내보내고, 파일을 올려 미리 본 뒤 적용한다(적용은 과정 가져오기와 같은 API) */
export function TransferTab() {
  const [kind, setKind] = useState<TransferKind>('templates');
  const inputRef = useRef<HTMLInputElement>(null);
  const exporter = useExportSettings();
  const preview = usePreviewSettingsImport();
  const apply = useApplyImport();
  const [message, setMessage] = useState<string | null>(null);

  const result = preview.data;
  const errorCount = result?.changes.reduce((n, c) => n + c.error, 0) ?? 0;

  function handleExport() {
    setMessage(null);
    exporter.mutate(kind, { onSuccess: ({ blob, fileName }) => saveFile(blob, fileName ?? `${kind}.json`) });
  }

  function handleFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setMessage(null);
    apply.reset();
    preview.mutate({ kind, file });
  }

  function handleApply() {
    if (!result) return;
    apply.mutate(result.jobId, {
      onSuccess: (res) => {
        setMessage(`적용했어요. 추가 ${res.added}건 · 변경 ${res.changed}건`);
        preview.reset();
      },
    });
  }

  const columns: DataTableColumn<SettingsImportRow>[] = [
    { key: 'target', header: '묶음', className: 'w-[14%] pl-10', cell: (r) => <span className={text}>{IMPORT_TARGET_LABEL[r.target]}</span> },
    { key: 'key', header: '항목', className: 'w-[24%] pl-0', cell: (r) => <span className={`${text} break-all`}>{r.key}</span> },
    { key: 'kind', header: '분류', className: 'w-[14%] pl-0', cell: (r) => <span className="font-bold text-neutral-700">{ROW_KIND_LABEL[r.kind]}</span> },
    {
      key: 'detail',
      header: '내용',
      className: 'pl-0',
      cell: (r) => {
        const lines = [...r.errors.map((e) => `${e.code} ${e.message}`), ...r.changes.map((c) => `${c.field} ${c.before ?? '(없음)'} → ${c.after ?? '(없음)'}`)];
        return (
          <div className={muted}>
            {(lines.length ? lines : ['-']).map((l, i) => (
              <div key={i}>{l}</div>
            ))}
          </div>
        );
      },
    },
  ];

  return (
    <div className="flex flex-col gap-8">
      <section aria-labelledby="transfer-title" className="flex flex-col gap-4">
        <h2 id="transfer-title" className={sectionTitle}>
          내보내기 · 가져오기
        </h2>
        <p className={notice}>다른 환경으로 옮기거나 백업할 때 써요. 의도·Q&A는 물어보기 관리에서 관리해요.</p>
        <div className="flex flex-wrap items-end gap-3">
          <div className="flex w-72 flex-col gap-1">
            <label htmlFor="transfer-kind" className={label}>
              종류
            </label>
            <select
              id="transfer-kind"
              value={kind}
              onChange={(e) => {
                setKind(e.target.value as TransferKind);
                preview.reset();
              }}
              className={`${field} cursor-pointer`}
            >
              {KINDS.map((k) => (
                <option key={k} value={k}>
                  {TRANSFER_KIND_LABEL[k]}
                </option>
              ))}
            </select>
          </div>
          <button type="button" onClick={handleExport} disabled={exporter.isPending} className={`${button} bg-zinc-600`}>
            내보내기
          </button>
          <input ref={inputRef} type="file" accept="application/json,.json" onChange={handleFile} className="sr-only" aria-label="가져올 파일 선택" tabIndex={-1} />
          <button type="button" onClick={() => inputRef.current?.click()} disabled={preview.isPending} className={`${button} bg-orange-600`}>
            파일 올려 미리보기
          </button>
        </div>
        {(exporter.isError || preview.isError || apply.isError) && (
          <p role="alert" className={alert}>
            {errorText(exporter.error ?? preview.error ?? apply.error)}
          </p>
        )}
        {message && (
          <p role="status" className={notice}>
            {message}
          </p>
        )}
      </section>

      {preview.isPending && (
        <p role="status" className={notice}>
          파일을 검사하는 중…
        </p>
      )}
      {result && (
        <section aria-labelledby="preview-title" className="flex flex-col gap-4">
          <h2 id="preview-title" className={sectionTitle}>
            미리보기 · {TRANSFER_KIND_LABEL[result.kind]}
          </h2>
          <ul className="flex flex-wrap gap-x-6 gap-y-1 text-base">
            {result.changes.map((c) => (
              <li key={c.target} className={muted}>
                <b className="text-zinc-900 dark:text-stone-50">{IMPORT_TARGET_LABEL[c.target]}</b> 추가 {c.add} · 변경 {c.change} · 그대로 {c.same} · 없음 {c.missing} · 오류 {c.error}
              </li>
            ))}
          </ul>
          <DataTable
            className="table-fixed"
            caption="설정 가져오기 미리보기"
            columns={columns}
            rows={result.rows}
            getRowKey={(r) => `${r.target}-${r.line ?? 'missing'}-${r.key}`}
            getRowClassName={(r) => (r.kind === 'ERROR' ? 'bg-red-400 dark:bg-red-400' : undefined)}
          />
          <div className="flex items-center justify-end gap-4">
            {errorCount > 0 && <span className={alert}>오류 {errorCount}건을 고쳐 다시 올려야 적용할 수 있어요.</span>}
            <button type="button" onClick={handleApply} disabled={errorCount > 0 || apply.isPending} className={`${button} bg-zinc-600`}>
              적용
            </button>
          </div>
        </section>
      )}
    </div>
  );
}
