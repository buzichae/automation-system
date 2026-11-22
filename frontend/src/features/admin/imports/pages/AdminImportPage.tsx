import { useRef, useState, type ChangeEvent } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ApiError } from '@/lib/api/errors';
import { saveFile } from '@/lib/download';
import { cn } from '@/lib/utils';
import type { ImportRow, ImportRowKind } from '../api';
import { useApplyImport, useDownloadImportTemplate, usePreviewCourseImport } from '../hooks';

/** 서버 상한과 같다(5MB). 넘으면 올리기 전에 막는다 */
const MAX_FILE_BYTES = 5 * 1024 * 1024;

const KIND_LABEL: Record<ImportRowKind, string> = { ADD: '추가', CHANGE: '변경', SAME: '그대로', MISSING: '이번 파일에 없음', ERROR: '오류' };

const button = 'rounded-lg px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
const strong = 'font-bold text-zinc-900';

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
}

/** 줄의 「내용」: 오류 → 변경 항목 → 경고 순서, 없으면 「-」 */
function rowDetail(row: ImportRow) {
  const lines = [
    ...row.errors.map((e) => `${e.code} ${e.message}`),
    ...row.changes.map((c) => `${c.field} ${c.before ?? '(없음)'} → ${c.after ?? '(없음)'}`),
    ...row.warnings.map((w) => `${w.code} ${w.message}`),
  ];
  return lines.length > 0 ? lines : ['-'];
}

/**
 * 과정 가져오기 (관리자, 시안 기준). 파일을 올리면 내용을 보여 주고 서버가 검증한 미리보기 표를 그린다.
 * 오류 줄이 하나라도 있으면 적용할 수 없다(서버도 422로 거부).
 * [양식 받기]는 시안에 없어 [파일 업로드] 옆에 임시로 더했다. 서버가 사용 중인 영역 기준으로 머리글 한 줄짜리 CSV를 준다.
 */
export function AdminImportPage() {
  const inputRef = useRef<HTMLInputElement>(null);
  const [fileText, setFileText] = useState<string | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const preview = usePreviewCourseImport();
  const apply = useApplyImport();
  const template = useDownloadImportTemplate();

  const result = preview.data;
  const hasErrors = !!result && result.summary.error > 0;

  async function handleFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setNotice(null);
    setFileError(null);
    apply.reset();
    template.reset();
    if (file.size > MAX_FILE_BYTES) {
      setFileError('파일이 너무 커요. 5MB 이하만 올릴 수 있어요.');
      return;
    }
    setFileText(await file.text());
    preview.mutate(file);
  }

  function handleTemplate() {
    template.mutate(undefined, { onSuccess: ({ blob, fileName }) => saveFile(blob, fileName ?? 'course_import_template.csv') });
  }

  function handleApply() {
    if (!result) return;
    apply.mutate(result.jobId, {
      onSuccess: (res) => {
        setNotice(`적용했어요. 추가 ${res.added}건 · 변경 ${res.changed}건 · 미완료 마감 ${res.recalculatedTasks}건 재계산`);
        preview.reset();
        setFileText(null);
      },
    });
  }

  const columns: DataTableColumn<ImportRow>[] = [
    { key: 'line', header: <span className="sr-only">줄</span>, className: 'w-[5.3%] pl-[31px] pr-0', cell: (r) => <span className={strong}>{r.line ?? ''}</span> },
    { key: 'key', header: '외부 키', className: 'w-[11%] pl-0', cell: (r) => <span className={strong}>{r.externalKey || '(비어 있음)'}</span> },
    { key: 'name', header: '과정 명', className: 'w-[19.2%] pl-0', cell: (r) => <span className={strong}>{r.name}</span> },
    { key: 'kind', header: '분류', className: 'w-[8.2%] pl-0', cell: (r) => <span className="font-bold text-neutral-700">{KIND_LABEL[r.kind]}</span> },
    {
      key: 'detail',
      header: '내용',
      className: 'pl-0',
      cell: (r) => (
        <div className={r.kind === 'ERROR' ? 'font-bold text-neutral-700' : 'font-medium text-neutral-700 dark:text-greyscale-300'}>
          {rowDetail(r).map((line, i) => (
            <div key={i}>{line}</div>
          ))}
        </div>
      ),
    },
  ];

  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">과정 가져오기</h1>
      {/* 시안: 설명 줄은 위에서 86px (제목과 2px 겹침) */}
      <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">
        파일을 읽어 미리보고 적용해요. 오류가 있으면 적용되지 않아요. 모두 고쳐서 다시 올려 주세요.
      </p>

      <div className="mt-[29px] flex flex-wrap gap-[9px]">
        <input ref={inputRef} type="file" accept=".csv,text/csv" onChange={(e) => void handleFile(e)} className="sr-only" aria-label="CSV 파일 선택" tabIndex={-1} />
        <button type="button" onClick={() => inputRef.current?.click()} disabled={preview.isPending} className={`${button} bg-orange-600`}>
          파일 업로드
        </button>
        <button
          type="button"
          onClick={handleTemplate}
          disabled={template.isPending}
          className={cn(button, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-neutral-500')}
        >
          양식 받기
        </button>
      </div>

      <div className="mt-8 flex h-40 rounded-lg bg-gray-200 dark:bg-greyscale-700 px-5 py-4 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)]">
        <pre
          aria-label="올린 파일 내용"
          tabIndex={0}
          className="flex-1 overflow-auto bg-slate-50 dark:bg-greyscale-800 px-2 py-1 font-sans text-lg font-semibold leading-7 text-zinc-600 dark:text-greyscale-300 whitespace-pre focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          {fileText ?? 'CSV 파일을 올리면 내용이 여기에 보여요.'}
        </pre>
      </div>

      {(fileError || preview.isError || apply.isError || template.isError) && (
        <p role="alert" className="mt-4 text-base font-medium text-red-800 dark:text-red-300">
          {fileError ?? errorText(preview.error ?? apply.error ?? template.error)}
        </p>
      )}
      {notice && (
        <p role="status" className="mt-4 text-base font-medium text-zinc-600 dark:text-greyscale-400">
          {notice}
        </p>
      )}

      <div className="mt-[34px]">
        {preview.isPending ? (
          <p role="status" className="text-base font-medium text-zinc-600 dark:text-greyscale-400">
            파일을 검사하는 중…
          </p>
        ) : !result ? (
          !notice && <EmptyState title="파일을 올리면 미리보기가 여기에 나와요." />
        ) : (
          // 시안: 적용 버튼은 표 아래 74px
          <div className="flex flex-col gap-[74px]">
            <DataTable
              className="table-fixed"
              caption="가져오기 미리보기"
              columns={columns}
              rows={result.rows}
              getRowKey={(r) => `${r.line ?? 'missing'}-${r.externalKey}`}
              getRowClassName={(r) => (r.kind === 'ERROR' ? 'bg-red-400 dark:bg-red-400' : undefined)}
            />
            <div className="flex items-center justify-end gap-4">
              {hasErrors && (
                <span className="text-base font-medium text-red-800 dark:text-red-300">오류 {result.summary.error}건을 고쳐 다시 올려야 적용할 수 있어요.</span>
              )}
              <button type="button" onClick={handleApply} disabled={hasErrors || apply.isPending} className={`${button} bg-zinc-600`}>
                적용
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
