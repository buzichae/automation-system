import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { useAreas } from '@/features/admin/master';
import { useMe } from '@/features/auth';
import { ApiError } from '@/lib/api/errors';
import { useUrlParam } from '@/lib/url-state';
import { useBusinessStore } from '@/stores/business';
import type { Task } from '@/types/api';
import { ScopeToggle, type TaskScope } from '../components/ScopeToggle';
import { SummaryCard } from '../components/SummaryCard';
import { tableActionButton, taskColumns } from '../components/taskColumns';
import { useAssigneeHome, useCompleteTask, useMyTasks } from '../hooks';

/** 한 화면에 보이는 최대 건수. 시안에 페이지 이동이 없어 한 번에 받는다 */
const PAGE_SIZE = 100;

/** 담당자 홈: 요약 카드 4장 + 할 일 표. 「전체 할 일」은 다른 영역을 볼 수 있는 영역 소속에게만 보인다 */
export function MyTasksPage() {
  const business = useBusinessStore((s) => s.business) ?? undefined;
  const { data: me } = useMe();
  const { data: areas } = useAreas();
  const [scopeParam, setScopeParam] = useUrlParam('scope');
  const [, setTaskParam] = useUrlParam('task');

  const myAreas = me?.user.areas ?? [];
  const canViewAll = (areas?.items ?? []).some((a) => a.canViewOtherAreas && myAreas.includes(a.name));
  const scope: TaskScope = canViewAll && scopeParam === 'all' ? 'all' : 'area';

  const home = useAssigneeHome(business);
  const always = useMyTasks({ business, status: ['ALWAYS'], size: 1 });
  const tasks = useMyTasks({ business, scope, size: PAGE_SIZE, sort: 'dueDate,asc' });
  const complete = useCompleteTask();

  const columns: DataTableColumn<Task>[] = [
    ...taskColumns({ onOpen: (id) => setTaskParam(String(id)) }),
    {
      key: 'complete',
      // 시안: 머리글 글자가 완료 버튼 안 글자와 같은 위치
      header: <span className="pl-[11px]">완료</span>,
      className: 'w-[9%] pl-0',
      // 상시 업무는 완료 대상이 아니다(메모만). 이미 완료한 건에는 버튼을 보이지 않는다
      cell: (t) =>
        t.isDone || t.status === 'ALWAYS' ? null : (
          <button
            type="button"
            disabled={complete.isPending}
            onClick={() => complete.mutate({ id: t.id })}
            className={tableActionButton}
          >
            완료
          </button>
        ),
    },
  ];

  return (
    <div className="flex flex-col gap-12">
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-4">
        <SummaryCard label="기한 지남" count={home.data?.counts.overdue} unit="건" tone="danger" badgeStatus="OVERDUE" badgeLabel="즉시 처리" />
        <SummaryCard label="마감 임박" count={home.data?.counts.dueSoon} unit="건" tone="warning" badgeStatus="DUE_SOON" badgeLabel="마감 임박" />
        <SummaryCard label="리더 확인 대기" count={home.data?.counts.awaitingReview} unit="건" tone="info" badgeStatus="AWAITING_REVIEW" badgeLabel="확인 필요" />
        <SummaryCard label="상시 업무" count={always.data?.total} unit="건" tone="neutral" badgeStatus="ALWAYS" badgeLabel="마감 없음" />
      </div>
      {(home.isError || always.isError) && (
        <ErrorState
          title="요약 숫자를 불러오지 못했어요."
          onRetry={() => {
            void home.refetch();
            void always.refetch();
          }}
          className="py-4"
        />
      )}

      <section aria-labelledby="my-tasks-heading" className="flex flex-col gap-4">
        {/* 시안: 제목 밑줄이 토글 아랫변보다 5px 아래 */}
        <div className="flex flex-wrap items-end justify-between gap-4">
          <h1 id="my-tasks-heading" className="-mb-[5px] border-b border-black pb-1 text-lg font-bold leading-6 text-zinc-900 dark:text-greyscale-50 dark:border-greyscale-50">
            할 일 목록
          </h1>
          {canViewAll && (
            <ScopeToggle
              value={scope}
              onChange={(next) => setScopeParam(next === 'all' ? 'all' : null)}
              labels={{ area: '내 할 일', all: '전체 할 일' }}
              groupLabel="할 일 범위"
            />
          )}
        </div>

        {complete.isError && (
          <p role="alert" className="text-base font-medium text-red-800 dark:text-red-300">
            {complete.error instanceof ApiError ? complete.error.message : '완료 처리하지 못했어요.'}
          </p>
        )}

        {tasks.isPending ? (
          <LoadingState label="할 일을 불러오는 중" />
        ) : tasks.isError ? (
          <ErrorState title="할 일을 불러오지 못했어요." onRetry={() => void tasks.refetch()} />
        ) : tasks.data.items.length === 0 ? (
          <EmptyState title="처리할 할 일이 없어요." />
        ) : (
          <>
            <DataTable className="table-fixed" caption="할 일 목록" columns={columns} rows={tasks.data.items} getRowKey={(t) => t.id} />
            {tasks.data.total > tasks.data.items.length && (
              <p className="text-sm text-stone-500">
                전체 {tasks.data.total}건 중 {tasks.data.items.length}건만 보여 줘요.
              </p>
            )}
          </>
        )}
      </section>
    </div>
  );
}
