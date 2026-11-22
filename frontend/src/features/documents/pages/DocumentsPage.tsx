import { generatePath, Link } from 'react-router';
import { paths } from '@/app/paths';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { nlpErrorText } from '@/lib/api/errors';
import { useBusinessStore } from '@/stores/business';
import type { PortalDocument } from '../api';
import { useDocuments } from '../hooks';
import { businessLabel } from '../labels';

const cellText = 'font-medium text-neutral-700 dark:text-greyscale-300';
/** 시안: 제목 밖의 열은 가운데 정렬 (표 1461px 기준 가운데 547 · 733 · 1040 · 1270px) */
const centered = 'px-0 text-center whitespace-nowrap';

/**
 * 문서 목록 (시안 기준). 문서 API는 사업이 꼭 필요해서 「전체 사업」이면 사업을 고르라고 안내한다.
 * 시안의 종류·시행일은 API에 없어 「-」로 둔다.
 */
export function DocumentsPage() {
  const business = useBusinessStore((s) => s.business);
  const documents = useDocuments(business ?? '');

  const columns: DataTableColumn<PortalDocument>[] = [
    {
      key: 'title',
      header: '제목',
      className: 'w-[35%] pl-[43px]',
      cell: (d) => (
        <Link
          to={generatePath(paths.docDetail, { id: d.id })}
          className="font-bold text-zinc-900 dark:text-greyscale-50 hover:underline focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          {d.title}
        </Link>
      ),
    },
    // 열 너비는 위 가운데 위치가 나오도록 계산한 값 (35% → 4.9% · 20.5% · 21.5% · 나머지)
    { key: 'kind', header: '종류', className: `w-[4.9%] ${centered}`, cell: () => <span className={cellText}>-</span> },
    { key: 'business', header: '사업', className: `w-[20.5%] ${centered}`, cell: (d) => <span className={cellText}>{businessLabel(d.business)}</span> },
    { key: 'effective', header: '시행일', className: `w-[21.5%] ${centered}`, cell: () => <span className={cellText}>-</span> },
    {
      key: 'format',
      header: <span className="sr-only">형식</span>,
      // 마지막 열은 오른쪽 118px을 비워 가운데가 1270px에 오게 한다
      className: `${centered} pr-[8.1%]`,
      cell: () => <span className={cellText}>PDF</span>,
    },
  ];

  return (
    // 시안: 제목 밑줄 아래 12px에 표
    <div className="flex flex-col gap-3">
      <h1 className="self-start border-b border-black dark:border-greyscale-50 pb-1 text-lg font-bold leading-6 text-zinc-900 dark:text-greyscale-50">
        문서
      </h1>
      {business === null ? (
        <EmptyState title="위에서 사업을 고르면 문서를 볼 수 있어요." />
      ) : documents.isPending ? (
        <LoadingState label="문서를 불러오는 중" />
      ) : documents.isError ? (
        <ErrorState title="문서 목록을 불러오지 못했어요." description={nlpErrorText(documents.error)} onRetry={() => void documents.refetch()} />
      ) : documents.data.documents.length === 0 ? (
        <EmptyState title="볼 수 있는 문서가 없어요." />
      ) : (
        <DataTable className="table-fixed" caption="문서 목록" columns={columns} rows={documents.data.documents} getRowKey={(d) => d.id} />
      )}
    </div>
  );
}
