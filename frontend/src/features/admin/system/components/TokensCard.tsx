import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { Pagination } from '@/components/common/Pagination';
import { useApiClientLogs, useApiClients, useRevokeApiClient, type ApiClient, type ApiClientLog } from '@/features/admin/api-clients';
import { ApiError } from '@/lib/api/errors';
import { alert, button, dateTime, muted, notice, sectionTitle, text } from '../styles';
import { TokenIssueDialog } from './TokenIssueDialog';

const PAGE_SIZE = 20;

/** 서비스 토큰 탭: 외부 시스템이 연동 API를 부를 때 쓰는 토큰 목록·발급·폐기와 호출 기록 */
export function TokensTab() {
  const [page, setPage] = useState(1);
  const [logPage, setLogPage] = useState(1);
  const clients = useApiClients({ page, size: PAGE_SIZE });
  const logs = useApiClientLogs({ page: logPage, size: PAGE_SIZE });
  const revoke = useRevokeApiClient();
  const [issuing, setIssuing] = useState(false);
  /** 폐기 확인 중인 토큰 (한 번 더 눌러야 폐기) */
  const [confirming, setConfirming] = useState<number | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const clientColumns: DataTableColumn<ApiClient>[] = [
    { key: 'name', header: '이름', className: 'w-[20%] pl-10', cell: (c) => <span className={text}>{c.name}</span> },
    { key: 'scope', header: '권한', className: 'w-[9%] pl-0', cell: (c) => <span className={muted}>{c.scope === 'WRITE' ? '쓰기' : '읽기'}</span> },
    { key: 'biz', header: '허용 사업', className: 'w-[16%] pl-0', cell: (c) => <span className={muted}>{c.businesses.length ? c.businesses.join(', ') : '모든 사업'}</span> },
    { key: 'created', header: '발급', className: 'w-[15%] pl-0', cell: (c) => <span className={muted}>{dateTime(c.createdAt)}</span> },
    { key: 'used', header: '마지막 사용', className: 'w-[15%] pl-0', cell: (c) => <span className={muted}>{dateTime(c.lastUsedAt)}</span> },
    { key: 'status', header: '상태', className: 'w-[9%] pl-0', cell: (c) => <span className={muted}>{c.status === 'ACTIVE' ? '사용 중' : '폐기됨'}</span> },
    {
      key: 'revoke',
      header: <span className="sr-only">폐기</span>,
      className: 'pl-0',
      cell: (c) =>
        c.status !== 'ACTIVE' ? null : confirming === c.id ? (
          <span className="flex gap-2">
            <button
              type="button"
              disabled={revoke.isPending}
              onClick={() =>
                revoke.mutate(c.id, {
                  onSuccess: () => {
                    setConfirming(null);
                    setMessage(`「${c.name}」 토큰을 폐기했어요. 이 토큰으로 부르면 401이 나요.`);
                  },
                })
              }
              className={`${button} bg-red-400 text-base`}
            >
              폐기 확인
            </button>
            <button type="button" onClick={() => setConfirming(null)} className={`${button} bg-zinc-600 text-base`}>
              취소
            </button>
          </span>
        ) : (
          <button
            type="button"
            onClick={() => {
              setMessage(null);
              setConfirming(c.id);
            }}
            className={`${button} bg-red-400`}
          >
            폐기
          </button>
        ),
    },
  ];

  const logColumns: DataTableColumn<ApiClientLog>[] = [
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
    <div className="flex flex-col gap-10">
      <section aria-labelledby="tokens-title" className="flex flex-col gap-3">
        <div className="flex items-center justify-between gap-4">
          <h2 id="tokens-title" className={sectionTitle}>
            서비스 토큰
          </h2>
          <button type="button" onClick={() => setIssuing(true)} className={`${button} bg-orange-600`}>
            토큰 발급
          </button>
        </div>
        <p className={notice}>외부 시스템이 과정 할 일 요약(연동 API)을 부를 때 써요. 원문은 발급할 때 한 번만 보여요.</p>
        {message && (
          <p role="status" className={notice}>
            {message}
          </p>
        )}
        {revoke.isError && (
          <p role="alert" className={alert}>
            {revoke.error instanceof ApiError ? revoke.error.message : '폐기하지 못했어요.'}
          </p>
        )}
        {clients.isPending ? (
          <LoadingState label="토큰을 불러오는 중" rows={3} />
        ) : clients.isError ? (
          <ErrorState title="토큰 목록을 불러오지 못했어요." onRetry={() => void clients.refetch()} />
        ) : clients.data.items.length === 0 ? (
          <EmptyState title="발급한 토큰이 없어요." className="py-8" />
        ) : (
          <>
            <DataTable className="table-fixed" caption="서비스 토큰" columns={clientColumns} rows={clients.data.items} getRowKey={(c) => c.id} />
            <Pagination label="토큰 목록 쪽 이동" page={page} size={PAGE_SIZE} total={clients.data.total} onChange={setPage} />
          </>
        )}
      </section>

      <section aria-labelledby="logs-title" className="flex flex-col gap-3">
        <h2 id="logs-title" className={sectionTitle}>
          호출 기록
        </h2>
        {logs.isPending ? (
          <LoadingState label="호출 기록을 불러오는 중" rows={3} />
        ) : logs.isError ? (
          <ErrorState title="호출 기록을 불러오지 못했어요." onRetry={() => void logs.refetch()} />
        ) : logs.data.items.length === 0 ? (
          <EmptyState title="호출 기록이 없어요." className="py-8" />
        ) : (
          <>
            <DataTable className="table-fixed" caption="토큰 호출 기록" columns={logColumns} rows={logs.data.items} getRowKey={(l) => l.id} />
            <Pagination label="호출 기록 쪽 이동" page={logPage} size={PAGE_SIZE} total={logs.data.total} onChange={setLogPage} />
          </>
        )}
      </section>

      <TokenIssueDialog open={issuing} onClose={() => setIssuing(false)} />
    </div>
  );
}
