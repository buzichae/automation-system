import { useState, type FormEvent } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { Pagination } from '@/components/common/Pagination';
import { DATE_INPUT_MAX, isValidDate } from '@/lib/date';
import type { AuditEntry, AuditQuery } from '../api';
import { useAuditLogs } from '../hooks';
import { AUDIT_ACTION_LABEL } from '../labels';
import { button, dateTime, field, label, muted, sectionTitle, text } from '../styles';

const PAGE_SIZE = 20;

/**
 * 감사 로그 찾기: 기간·사람·동작으로 거른다(「찾기」를 눌러 반영).
 * 시안 4칸의 「감사 로그」 칸은 최근 기록만 보여 주고, 찾기는 4칸 아래 「추가 설정」에 둔다(사용자 결정 11/22).
 */
export function AuditSearchSection() {
  const [query, setQuery] = useState<AuditQuery>({ page: 1, size: PAGE_SIZE });
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [user, setUser] = useState('');
  const [action, setAction] = useState('');
  const logs = useAuditLogs(query);

  // 날짜 검사는 브라우저 기본 검사에 맡긴다(max로 연도 4자리, 종료일 min=시작일). 틀린 날짜면 「찾기」가 막히고 안내가 뜬다
  function handleSearch(e: FormEvent) {
    e.preventDefault();
    setQuery({ from: from || undefined, to: to || undefined, user: user.trim() || undefined, action: action || undefined, page: 1, size: PAGE_SIZE });
  }

  const columns: DataTableColumn<AuditEntry>[] = [
    { key: 'at', header: '시각', className: 'w-[17%] pl-10', cell: (a) => <span className={muted}>{dateTime(a.at)}</span> },
    {
      key: 'actor',
      header: '처리자',
      className: 'w-[18%] pl-0',
      cell: (a) => <span className={`${text} break-all`}>{a.actor ? (a.actor.name ?? a.actor.email) : '시스템'}</span>,
    },
    { key: 'action', header: '동작', className: 'w-[17%] pl-0', cell: (a) => <span className={text}>{AUDIT_ACTION_LABEL[a.action] ?? a.action}</span> },
    { key: 'detail', header: '내용', className: 'pl-0', cell: (a) => <span className={`${muted} break-words`}>{a.detail ?? '-'}</span> },
  ];

  return (
    <section aria-labelledby="audit-search-title" className="flex flex-col gap-4">
      <h3 id="audit-search-title" className={sectionTitle}>
        감사 로그 찾기
      </h3>
      <form onSubmit={handleSearch} className="flex flex-wrap items-end gap-3">
        <div className="flex flex-col gap-1">
          <label htmlFor="audit-from" className={label}>
            시작일
          </label>
          <input id="audit-from" type="date" max={DATE_INPUT_MAX} value={from} onChange={(e) => setFrom(e.target.value)} className={`${field} w-40`} />
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="audit-to" className={label}>
            종료일
          </label>
          <input
            id="audit-to"
            type="date"
            min={isValidDate(from) ? from : undefined}
            max={DATE_INPUT_MAX}
            value={to}
            onChange={(e) => setTo(e.target.value)}
            className={`${field} w-40`}
          />
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="audit-user" className={label}>
            처리자 이메일
          </label>
          <input id="audit-user" value={user} onChange={(e) => setUser(e.target.value)} className={`${field} w-56`} />
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="audit-action" className={label}>
            동작
          </label>
          <select id="audit-action" value={action} onChange={(e) => setAction(e.target.value)} className={`${field} w-48 cursor-pointer`}>
            <option value="">전체</option>
            {Object.entries(AUDIT_ACTION_LABEL).map(([value, name]) => (
              <option key={value} value={value}>
                {name}
              </option>
            ))}
          </select>
        </div>
        <button type="submit" className={`${button} bg-orange-600`}>
          찾기
        </button>
      </form>

      {logs.isPending ? (
        <LoadingState label="감사 로그를 불러오는 중" />
      ) : logs.isError ? (
        <ErrorState title="감사 로그를 불러오지 못했어요." onRetry={() => void logs.refetch()} />
      ) : logs.data.items.length === 0 ? (
        <EmptyState title="조건에 맞는 기록이 없어요." className="py-8" />
      ) : (
        <>
          <DataTable className="table-fixed" caption="감사 로그" columns={columns} rows={logs.data.items} getRowKey={(a) => a.id} />
          <Pagination
            label="감사 로그 쪽 이동"
            page={query.page ?? 1}
            size={PAGE_SIZE}
            total={logs.data.total}
            onChange={(p) => setQuery((q) => ({ ...q, page: p }))}
          />
        </>
      )}
    </section>
  );
}
