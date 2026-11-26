import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { Pagination } from '@/components/common/Pagination';
import { useApiClients, useRevokeApiClient, type ApiClient } from '@/features/admin/api-clients';
import { ApiError } from '@/lib/api/errors';
import { card, cardButton, cardButtonPlain, cardDesc, cardTitle } from '../styles';
import { TokenIssueDialog } from './TokenIssueDialog';

const PAGE_SIZE = 20;
/** 시안: 칸 안 표는 머리글 46px · 줄 48px, 글자 16px */
const cell = 'text-base font-medium leading-6 text-brand-black dark:text-greyscale-50';

/**
 * 서비스 토큰 칸 (시안 11/22): 이름 · 사업 · 상태 · 관리(폐기). 외부 시스템이 연동 API를 부를 때 쓰는 토큰이다.
 * 폐기는 한 번 더 눌러야 한다(시안 없음). 권한·발급일·마지막 사용은 시안 표에 없어 뺐고, 호출 기록은 4칸 아래에 있다.
 */
export function TokensCard() {
  const [page, setPage] = useState(1);
  const clients = useApiClients({ page, size: PAGE_SIZE });
  const revoke = useRevokeApiClient();
  const [issuing, setIssuing] = useState(false);
  /** 폐기 확인 중인 토큰 (한 번 더 눌러야 폐기) */
  const [confirming, setConfirming] = useState<number | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const columns: DataTableColumn<ApiClient>[] = [
    { key: 'name', header: '이름', className: 'w-[40%] pl-[30px]', cell: (c) => <span className={`${cell} break-all`}>{c.name}</span> },
    { key: 'biz', header: '사업', className: 'w-[22%] pl-0', cell: (c) => <span className={cell}>{c.businesses.length ? c.businesses.join(', ') : '모든 사업'}</span> },
    { key: 'status', header: '상태', className: 'w-[22%] pl-0', cell: (c) => <span className={cell}>{c.status === 'ACTIVE' ? '활성' : '폐기됨'}</span> },
    {
      key: 'revoke',
      header: '관리',
      className: 'pl-0',
      cell: (c) =>
        c.status !== 'ACTIVE' ? null : confirming === c.id ? (
          <span className="flex flex-wrap gap-1">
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
              className={`${cardButton} bg-brand-warning text-white`}
            >
              폐기 확인
            </button>
            <button type="button" onClick={() => setConfirming(null)} className={`${cardButton} ${cardButtonPlain}`}>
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
            className={`${cardButton} ${cardButtonPlain}`}
          >
            폐기
          </button>
        ),
    },
  ];

  return (
    <section aria-labelledby="tokens-title" className={card}>
      <div className="flex items-center justify-between gap-4">
        <h2 id="tokens-title" className={cardTitle}>
          서비스 토큰
        </h2>
        <button
          type="button"
          onClick={() => setIssuing(true)}
          className="rounded-lg bg-orange-600 px-3 py-1 text-base font-bold leading-6 text-white whitespace-nowrap cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          토큰 발급
        </button>
      </div>
      {message && (
        <p role="status" className={`mt-1 ${cardDesc}`}>
          {message}
        </p>
      )}
      {revoke.isError && (
        <p role="alert" className="mt-1 text-xs font-medium text-red-800 dark:text-red-300">
          {revoke.error instanceof ApiError ? revoke.error.message : '폐기하지 못했어요.'}
        </p>
      )}
      {/* 시안: 표는 칸 안에서 스크롤된다 */}
      <div className="mt-3 min-h-0 flex-1 overflow-y-auto">
        {clients.isPending ? (
          <LoadingState label="토큰을 불러오는 중" rows={2} />
        ) : clients.isError ? (
          <ErrorState title="토큰 목록을 불러오지 못했어요." onRetry={() => void clients.refetch()} />
        ) : clients.data.items.length === 0 ? (
          <EmptyState title="발급한 토큰이 없어요." className="py-6" />
        ) : (
          <>
            <DataTable className="table-fixed min-w-0" headerClassName="h-[46px] [&>th]:text-base [&>th]:leading-6" getRowClassName={() => 'h-12'} caption="서비스 토큰" columns={columns} rows={clients.data.items} getRowKey={(c) => c.id} />
            <Pagination label="토큰 목록 쪽 이동" page={page} size={PAGE_SIZE} total={clients.data.total} onChange={setPage} />
          </>
        )}
      </div>

      <TokenIssueDialog open={issuing} onClose={() => setIssuing(false)} />
    </section>
  );
}
