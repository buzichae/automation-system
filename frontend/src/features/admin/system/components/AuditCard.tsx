import { useEffect, useRef } from 'react';
import { useIsMutating } from '@tanstack/react-query';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import type { AuditEntry } from '../api';
import { useAuditLogs } from '../hooks';
import { AUDIT_ACTION_LABEL } from '../labels';
import { card, cardTitle } from '../styles';

const RECENT_SIZE = 20;
/** 시안: 칸 안 표는 머리글 46px · 줄 48px, 글자 16px */
const cell = 'text-base font-medium leading-6 text-brand-black dark:text-greyscale-50';

/** "2026-10-29T14:06:00+09:00" → "10/29 14:06" (시안 표기, 시간대 변환 없이 문자열만 자른다) */
function shortTime(value: string) {
  return `${value.slice(5, 7)}/${value.slice(8, 10)} ${value.slice(11, 16)}`;
}

/** 감사 로그 칸 (시안 11/22): 최근 기록 20건(시각 · 처리자 · 동작 · 내용). 거르기는 4칸 아래 「감사 로그 찾기」 */
export function AuditCard() {
  const logs = useAuditLogs({ page: 1, size: RECENT_SIZE });
  const { refetch } = logs;

  // 같은 화면의 다른 칸(설정 저장·토큰 발급/폐기·가져오기 적용)에서 한 일도 바로 보이도록, 처리가 끝나면 다시 불러온다
  const mutating = useIsMutating();
  const wasMutating = useRef(false);
  useEffect(() => {
    if (wasMutating.current && mutating === 0) void refetch();
    wasMutating.current = mutating > 0;
  }, [mutating, refetch]);

  const columns: DataTableColumn<AuditEntry>[] = [
    { key: 'at', header: '시각', className: 'w-[17%] pl-[30px]', cell: (a) => <span className={`${cell} whitespace-nowrap`}>{shortTime(a.at)}</span> },
    { key: 'actor', header: '처리자', className: 'w-[13%] pl-0', cell: (a) => <span className={`${cell} break-all`}>{a.actor ? (a.actor.name ?? a.actor.email) : '시스템'}</span> },
    { key: 'action', header: '동작', className: 'w-[17%] pl-0', cell: (a) => <span className={cell}>{AUDIT_ACTION_LABEL[a.action] ?? a.action}</span> },
    { key: 'detail', header: '내용', className: 'pl-0', cell: (a) => <span className={`${cell} break-words`}>{a.detail ?? '-'}</span> },
  ];

  return (
    <section aria-labelledby="audit-title" className={card}>
      <h2 id="audit-title" className={cardTitle}>
        감사 로그
      </h2>
      {/* 시안: 표는 칸 안에서 스크롤된다 */}
      <div className="mt-3 min-h-0 flex-1 overflow-y-auto">
        {logs.isPending ? (
          <LoadingState label="감사 로그를 불러오는 중" rows={3} />
        ) : logs.isError ? (
          <ErrorState title="감사 로그를 불러오지 못했어요." onRetry={() => void logs.refetch()} />
        ) : logs.data.items.length === 0 ? (
          <EmptyState title="기록이 없어요." className="py-6" />
        ) : (
          <DataTable className="table-fixed min-w-0" headerClassName="h-[46px] [&>th]:text-base [&>th]:leading-6" getRowClassName={() => 'h-12'} caption="최근 감사 로그" columns={columns} rows={logs.data.items} getRowKey={(a) => a.id} />
        )}
      </div>
    </section>
  );
}
