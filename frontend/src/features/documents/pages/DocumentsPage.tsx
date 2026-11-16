import { generatePath, Link } from 'react-router';
import { paths } from '@/app/paths';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { useBusinessStore } from '@/stores/business';
import type { PortalDocument } from '../api';
import { useDocuments } from '../hooks';
import { businessLabel } from '../labels';

const cellText = 'font-medium text-neutral-700 dark:text-stone-300';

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
      className: 'w-[36%] pl-10',
      cell: (d) => (
        <Link
          to={generatePath(paths.docDetail, { id: d.id })}
          className="font-bold text-zinc-900 dark:text-stone-50 hover:underline focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          {d.title}
        </Link>
      ),
    },
    { key: 'kind', header: '종류', className: 'w-[13%] pl-0', cell: () => <span className={cellText}>-</span> },
    { key: 'business', header: '사업', className: 'w-[19%] pl-0', cell: (d) => <span className={cellText}>{businessLabel(d.business)}</span> },
    { key: 'effective', header: '시행일', className: 'w-[16%] pl-0', cell: () => <span className={cellText}>-</span> },
    {
      key: 'format',
      header: <span className="sr-only">형식</span>,
      className: 'pl-0',
      cell: () => <span className={cellText}>PDF</span>,
    },
  ];

  return (
    <div className="flex flex-col gap-4">
      <h1 className="self-start border-b border-black dark:border-stone-50 pb-1 text-lg font-bold leading-6 text-zinc-900 dark:text-stone-50">
        문서
      </h1>
      {business === null ? (
        <EmptyState title="위에서 사업을 고르면 문서를 볼 수 있어요." />
      ) : documents.isPending ? (
        <LoadingState label="문서를 불러오는 중" />
      ) : documents.isError ? (
        <ErrorState title="문서 목록을 불러오지 못했어요." onRetry={() => void documents.refetch()} />
      ) : documents.data.documents.length === 0 ? (
        <EmptyState title="볼 수 있는 문서가 없어요." />
      ) : (
        <DataTable className="table-fixed" caption="문서 목록" columns={columns} rows={documents.data.documents} getRowKey={(d) => d.id} />
      )}
    </div>
  );
}
