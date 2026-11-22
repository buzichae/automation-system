import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { useApplyImport } from '@/features/admin/imports';
import { ApiError } from '@/lib/api/errors';
import type { SettingsImportRow, TransferKind } from '../api';
import { useExportSettings, usePreviewSettingsImport } from '../hooks';
import { IMPORT_TARGET_LABEL, TRANSFER_KIND_LABEL } from '../labels';
import { alert, button, card, cardButton, cardButtonPlain, cardDesc, cardField, cardLabel, cardTitle, muted, sectionTitle, text } from '../styles';
import { ImportFileDialog } from './ImportFileDialog';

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

/**
 * 데이터 내보내기, 가져오기 칸 (시안 11/22). 종류를 골라 파일로 내보내고, 파일을 올려 미리 본 뒤 적용한다
 * (적용은 과정 가져오기와 같은 API). 종류 고르기는 시안에 없지만 API가 종류마다 따로라 더했다.
 * 미리보기 표는 칸에 들어가지 않아 4칸 아래 한 줄 전체로 나온다(`lg:order-last`, 바깥이 grid일 때).
 */
export function TransferCard() {
  const [kind, setKind] = useState<TransferKind>('templates');
  const [picking, setPicking] = useState(false);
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

  function handleFile(file: File) {
    setPicking(false);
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
    <>
      <section aria-labelledby="transfer-title" className={card}>
        <h2 id="transfer-title" className={cardTitle}>
          데이터 내보내기, 가져오기
        </h2>
        <p className={cardDesc}>시스템 데이터를 백업 파일로 내보내거나, 백업 파일을 올려와 미리보기 검증 후 반영합니다.</p>

        <div className="mt-3 flex items-center gap-2">
          <label htmlFor="transfer-kind" className={`${cardLabel} shrink-0`}>
            종류
          </label>
          <select
            id="transfer-kind"
            value={kind}
            onChange={(e) => {
              setKind(e.target.value as TransferKind);
              preview.reset();
            }}
            className={`${cardField} w-40 cursor-pointer`}
          >
            {KINDS.map((k) => (
              <option key={k} value={k}>
                {TRANSFER_KIND_LABEL[k]}
              </option>
            ))}
          </select>
        </div>

        <div className="mt-3 flex items-center justify-between gap-3 rounded-lg bg-greyscale-200 dark:bg-greyscale-800 px-2.5 py-3">
          <div className="flex min-w-0 flex-col">
            <span className="text-body-medium-2 text-brand-black dark:text-greyscale-50">데이터 내보내기 (Export)</span>
            <span className={cardDesc}>현재 사업·템플릿·기준 데이터를 파일로 내려받습니다</span>
          </div>
          <button type="button" onClick={handleExport} disabled={exporter.isPending} className={`${cardButton} ${cardButtonPlain}`}>
            내보내기
          </button>
        </div>
        <div className="mt-3 flex items-center justify-between gap-3 rounded-lg bg-greyscale-200 dark:bg-greyscale-800 px-2.5 py-3">
          <div className="flex min-w-0 flex-col">
            <span className="text-body-medium-2 text-brand-black dark:text-greyscale-50">데이터 가져오기 (Import)</span>
            <span className={cardDesc}>파일 업로드 후 미리보기 확인을 거쳐 안전하게 적용합니다.</span>
          </div>
          <button
            type="button"
            onClick={() => {
              setMessage(null);
              setPicking(true);
            }}
            disabled={preview.isPending}
            className={`${cardButton} bg-orange-600 text-white`}
          >
            가져오기
          </button>
        </div>
        <p className={`mt-3 ${cardDesc}`}>
          가져오기 실행 시 즉시 덮어쓰지 않고 <b className="text-brand-black dark:text-greyscale-50">미리보기 → 적용</b> 단계를 거칩니다
        </p>

        {(exporter.isError || preview.isError || apply.isError) && (
          <p role="alert" className="mt-2 text-xs font-medium text-red-800 dark:text-red-300">
            {errorText(exporter.error ?? preview.error ?? apply.error)}
          </p>
        )}
        {preview.isPending && (
          <p role="status" className={`mt-2 ${cardDesc}`}>
            파일을 검사하는 중…
          </p>
        )}
        {message && (
          <p role="status" className="mt-2 text-xs font-medium text-zinc-600 dark:text-greyscale-400">
            {message}
          </p>
        )}
        <ImportFileDialog open={picking} onClose={() => setPicking(false)} onPick={handleFile} />
      </section>

      {result && (
        <section aria-labelledby="preview-title" className="flex flex-col gap-4 lg:order-last lg:col-span-2">
          <h2 id="preview-title" className={sectionTitle}>
            가져오기 미리보기 · {TRANSFER_KIND_LABEL[result.kind]}
          </h2>
          <ul className="flex flex-wrap gap-x-6 gap-y-1 text-base">
            {result.changes.map((c) => (
              <li key={c.target} className={muted}>
                <b className="text-zinc-900 dark:text-greyscale-50">{IMPORT_TARGET_LABEL[c.target]}</b> 추가 {c.add} · 변경 {c.change} · 그대로 {c.same} · 없음 {c.missing} · 오류 {c.error}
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
            <button type="button" onClick={() => preview.reset()} className={`${button} bg-zinc-600`}>
              닫기
            </button>
            <button type="button" onClick={handleApply} disabled={errorCount > 0 || apply.isPending} className={`${button} bg-orange-600`}>
              적용
            </button>
          </div>
        </section>
      )}
    </>
  );
}
