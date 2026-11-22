import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { JobStatusNotice, useKnowledge, type KnowledgeDocument } from '@/features/admin/ask';
import { nlpErrorText } from '@/lib/api/errors';
import { DocumentUploadDialog } from '../components/DocumentUploadDialog';

const text = 'font-medium text-zinc-900 dark:text-greyscale-50';
const muted = 'font-medium text-neutral-700 dark:text-greyscale-300';

/**
 * 문서 업로드 (관리자, 시안 기준). 목록은 NLP 지식 전체 조회의 문서이고, 등록은 반영 작업(202)이 끝나야 목록에 나온다.
 * 시안의 종류·시행일은 API에 없어 「-」, 삭제는 API가 없어 버튼을 꺼 둔다.
 */
export function AdminDocumentsPage() {
  const knowledge = useKnowledge();
  const [uploadOpen, setUploadOpen] = useState(false);
  const [job, setJob] = useState<{ id: string; title: string } | null>(null);

  const documents = knowledge.data?.documents ?? [];

  const columns: DataTableColumn<KnowledgeDocument>[] = [
    {
      key: 'title',
      header: '제목',
      className: 'w-[31.7%] pl-[43px]',
      cell: (d) => (
        <span className={text}>
          {d.title}
          {!d.active && <span className="ml-1 text-sm text-stone-500">(꺼짐)</span>}
        </span>
      ),
    },
    { key: 'kind', header: '종류', className: 'w-[12.5%] pl-0', cell: () => <span className={text}>-</span> },
    { key: 'business', header: '사업', className: 'w-[13.2%] pl-0', cell: (d) => <span className={muted}>{d.business === '' ? '공통' : d.business}</span> },
    { key: 'effective', header: '시행일', className: 'w-[16.8%] pl-0', cell: () => <span className={muted}>-</span> },
    {
      key: 'extract',
      header: '텍스트 추출',
      className: 'w-[16.2%] pl-0',
      cell: (d) => <span className={muted}>{d.status === 'ready' ? '완료' : '텍스트 없음 (검색 제외)'}</span>,
    },
    {
      key: 'delete',
      header: <span className="sr-only">삭제</span>,
      className: 'pl-0',
      cell: () => (
        <button type="button" disabled title="문서 삭제 API가 아직 없어요" className="relative top-px rounded-lg bg-red-400 px-3 py-1 text-lg font-bold leading-7 text-white disabled:cursor-not-allowed disabled:opacity-50">
          삭제
        </button>
      ),
    },
  ];

  return (
    <div className="flex flex-col">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">문서 업로드</h1>
          <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">PDF는 최대 16MB예요. 텍스트가 없는 스캔 PDF는 검색에서 빠져요.</p>
        </div>
        <button
          type="button"
          onClick={() => setUploadOpen(true)}
          className="mt-[67px] rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          문서 등록
        </button>
      </div>

      <JobStatusNotice
        jobId={job?.id ?? null}
        pendingText={`「${job?.title ?? ''}」 문서의 텍스트를 추출하는 중이에요. 끝나면 목록에 나와요.`}
        doneText={`「${job?.title ?? ''}」 문서를 등록했어요.`}
        className="mt-4"
      />

      <div className="mt-6">
        {knowledge.isPending ? (
          <LoadingState label="문서를 불러오는 중" />
        ) : knowledge.isError ? (
          <ErrorState title="문서 목록을 불러오지 못했어요." description={nlpErrorText(knowledge.error)} onRetry={() => void knowledge.refetch()} />
        ) : documents.length === 0 ? (
          <EmptyState title="등록된 문서가 없어요." />
        ) : (
          <DataTable className="table-fixed" caption="등록된 문서" columns={columns} rows={documents} getRowKey={(d) => d.id} />
        )}
      </div>

      <DocumentUploadDialog
        open={uploadOpen}
        onClose={() => setUploadOpen(false)}
        onStarted={(id, title) => {
          setUploadOpen(false);
          setJob({ id, title });
        }}
      />
    </div>
  );
}
