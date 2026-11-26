import { useState, type ReactNode } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { ApiError } from '@/lib/api/errors';
import { weekdayLabel } from '@/lib/date';
import { cn } from '@/lib/utils';
import type { Holiday } from '@/types/api';
import { HolidayAddDialog } from '../components/HolidayAddDialog';
import { useAreas, useBusinesses, useDeleteHoliday, useHolidays, useOrgUnits } from '../hooks';

const text = 'font-medium text-zinc-900 dark:text-greyscale-50';

/** 오늘 날짜 "YYYY-MM-DD" (브라우저 날짜 기준) */
function today() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** 기준 정보 한 줄: 이름(굵게) + 값들. 사용 안 함은 취소선 */
/** 시안: 값은 254px부터 251px 칸마다 가운데 정렬 (예: 「사업 1」 354px, 「조직 단위 1」 339px) */
function MasterRow({ title, items, last }: { title: string; items: { key: number; name: string; active: boolean }[] | undefined; last?: boolean }) {
  return (
    <div className={cn('flex min-h-16 items-center bg-white dark:bg-brand-dark-card', !last && 'border-b border-black dark:border-greyscale-500')}>
      {/* 모바일 시안 없음(임시): lg 미만에서는 제목 칸을 좁히고 값은 글자 폭만큼 줄 바꿈한다 */}
      <div className="w-24 shrink-0 pl-4 lg:w-[254px] lg:pl-[44px] text-lg font-bold leading-7 text-zinc-900 dark:text-greyscale-50">{title}</div>
      <ul className="flex min-w-0 flex-1 flex-wrap gap-x-4 gap-y-1 py-4 pr-4 lg:gap-0 lg:pr-0">
        {(items ?? []).map((i) => (
          <li key={i.key} className={cn('lg:w-[251px] text-center text-lg font-medium leading-7 text-zinc-900 dark:text-greyscale-50', !i.active && 'line-through text-stone-500')}>
            {i.name}
            {!i.active && <span className="sr-only"> (사용 안 함)</span>}
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * 기준 정보 (관리자, 시안 기준): 사업·영역·조직 단위를 보고, 공휴일·회사 휴무일을 관리한다.
 * 휴무일은 오늘 이후 것만 보인다(올해·내년). 회사 휴무일(수동)만 지울 수 있다.
 */
export function AdminMasterPage() {
  const year = Number(today().slice(0, 4));
  const businesses = useBusinesses();
  const areas = useAreas();
  const orgUnits = useOrgUnits();
  const thisYear = useHolidays(year);
  const nextYear = useHolidays(year + 1);
  const remove = useDeleteHoliday();
  const [adding, setAdding] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  const masterLoading = businesses.isPending || areas.isPending || orgUnits.isPending;
  const masterError = businesses.isError || areas.isError || orgUnits.isError;
  const holidays = [...(thisYear.data?.items ?? []), ...(nextYear.data?.items ?? [])]
    .filter((h) => h.date >= today())
    .sort((a, b) => a.date.localeCompare(b.date));

  const columns: DataTableColumn<Holiday>[] = [
    { key: 'date', header: '날짜', className: 'w-[26.6%] pl-[43px]', cell: (h) => <span className={text}>{h.date} ({weekdayLabel(h.date)})</span> },
    { key: 'name', header: '이름', className: 'w-[32.6%] pl-0', cell: (h) => <span className={text}>{h.name}</span> },
    { key: 'source', header: '출처', className: 'w-[30.1%] pl-0', cell: (h) => <span className={text}>{h.source === 'API' ? 'API' : '수동'}</span> },
    {
      key: 'delete',
      header: <span className="sr-only">삭제</span>,
      className: 'pl-0',
      cell: (h) =>
        h.source === 'MANUAL' ? (
          <button
            type="button"
            disabled={remove.isPending}
            onClick={() => {
              setNotice(null);
              remove.mutate(h.id, { onSuccess: (res) => setNotice(`${res.date} 휴무일을 지웠어요. 미완료 마감 ${res.recalculatedTasks}건을 다시 계산했어요.`) });
            }}
            className="relative top-px rounded-lg bg-zinc-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
          >
            삭제
          </button>
        ) : null,
    },
  ];

  let holidayBody: ReactNode;
  if (thisYear.isPending || nextYear.isPending) holidayBody = <LoadingState label="휴무일을 불러오는 중" rows={3} />;
  else if (thisYear.isError || nextYear.isError)
    holidayBody = (
      <ErrorState
        title="휴무일을 불러오지 못했어요."
        onRetry={() => {
          void thisYear.refetch();
          void nextYear.refetch();
        }}
      />
    );
  else if (holidays.length === 0) holidayBody = <EmptyState title="앞으로 남은 휴무일이 없어요." className="py-8" />;
  else holidayBody = <DataTable className="table-fixed" caption="공휴일과 회사 휴무일" columns={columns} rows={holidays} getRowKey={(h) => h.id} />;

  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">기준 정보</h1>
      <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">
        사업·영역·조직 단위와 쉬는 날을 봐요. 쉬는 날이 바뀌면 영향받는 미완료 마감이 다시 계산돼요.
      </p>

      {notice && (
        <p role="status" className="mt-4 text-base font-medium text-zinc-600 dark:text-greyscale-400">
          {notice}
        </p>
      )}
      {remove.isError && (
        <p role="alert" className="mt-4 text-base font-medium text-red-800 dark:text-red-300">
          {remove.error instanceof ApiError ? remove.error.message : '지우지 못했어요. 잠시 뒤 다시 시도해 주세요.'}
        </p>
      )}

      <section aria-label="사업·영역·조직 단위" className="mt-[62px]">
        {masterLoading ? (
          <LoadingState label="기준 정보를 불러오는 중" rows={3} />
        ) : masterError ? (
          <ErrorState
            title="기준 정보를 불러오지 못했어요."
            onRetry={() => {
              void businesses.refetch();
              void areas.refetch();
              void orgUnits.refetch();
            }}
          />
        ) : (
          <div className="shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)]">
            <MasterRow title="사업" items={businesses.data?.items.map((b) => ({ key: b.id, name: b.name, active: b.active }))} />
            <MasterRow title="영역" items={areas.data?.items.map((a) => ({ key: a.id, name: a.name, active: a.active }))} />
            <MasterRow title="조직 단위" items={orgUnits.data?.items.map((o) => ({ key: o.id, name: o.name, active: o.active }))} last />
          </div>
        )}
      </section>

      <section aria-labelledby="holidays-title" className="mt-[73px] flex flex-col gap-2.5">
        <div className="flex items-center justify-between gap-4">
          <h2 id="holidays-title" className="text-lg font-bold leading-7 text-neutral-700 dark:text-greyscale-300">
            공휴일, 회사 휴무일
          </h2>
          <button
            type="button"
            onClick={() => {
              setNotice(null);
              setAdding(true);
            }}
            className="w-32 shrink-0 rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
          >
            휴무일에 추가
          </button>
        </div>
        {holidayBody}
      </section>

      <HolidayAddDialog
        open={adding}
        onClose={() => setAdding(false)}
        onDone={(created) => {
          setAdding(false);
          setNotice(`${created.date} ${created.name}을(를) 휴무일에 추가했어요. 미완료 마감 ${created.recalculatedTasks}건을 다시 계산했어요.`);
        }}
      />
    </div>
  );
}
