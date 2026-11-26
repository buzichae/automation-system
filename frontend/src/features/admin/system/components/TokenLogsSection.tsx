import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { Pagination } from '@/components/common/Pagination';
import { useApiClientLogs, type ApiClientLog } from '@/features/admin/api-clients';
import { dateTime, muted, sectionTitle, text } from '../styles';

const PAGE_SIZE = 20;

/** 서비스 토큰 호출 기록 (시안 없음 — 4칸 아래 「추가 설정」에 둔다) */
export function TokenLogsSection() {
  const [page, setPage] = useState(1);
  const logs = useApiClientLogs({ page, size: PAGE_SIZE });

  const columns: DataTableColumn<ApiClientLog>[] = [
    { key: 'at', header: '시각', className: 'w-[18%] pl-10', cell: (l) => <span className={muted}>{dateTime(l.at)}</span> },
    { key: 'client', header: '토큰', className: 'w-[20%] pl-0', cell: (l) => <span className={text}>{l.clientName}</span> },
    { key: 'method', header: '방식', className: 'w-[10%] pl-0', cell: (l) => <span className={muted}>{l.method}</span> },
    { key: 'path', header: '경로', className: 'pl-0', cell: (l) => <span className={`${muted} break-all`}>{l.path}</span> },
    {
      key: 'status',
      header: '결과',
      className: 'w-[10%] pl-0',
      cell: (l) => <span className={l.statusCode >= 400 ? 'font-bold text-red-800 dark:text-red-300' : muted}>{l.statusCode}</span>,
    },
  ];

  return (
    <section aria-labelledby="token-logs-title" className="flex flex-col gap-3">
      <h3 id="token-logs-title" className={sectionTitle}>
        토큰 호출 기록
      </h3>
      {logs.isPending ? (
        <LoadingState label="호출 기록을 불러오는 중" rows={3} />
      ) : logs.isError ? (
        <ErrorState title="호출 기록을 불러오지 못했어요." onRetry={() => void logs.refetch()} />
      ) : logs.data.items.length === 0 ? (
        <EmptyState title="호출 기록이 없어요." className="py-8" />
      ) : (
        <>
          <DataTable className="table-fixed" caption="토큰 호출 기록" columns={columns} rows={logs.data.items} getRowKey={(l) => l.id} />
          <Pagination label="호출 기록 쪽 이동" page={page} size={PAGE_SIZE} total={logs.data.total} onChange={setPage} />
        </>
      )}
    </section>
  );
}
