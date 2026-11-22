import { useState } from 'react';
import { Link } from 'react-router';
import { paths } from '@/app/paths';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { StatusBadge } from '@/components/common/StatusBadge';
import { tableActionButton, taskColumns, useReviewTask, useReviewTasks } from '@/features/tasks';
import { ApiError } from '@/lib/api/errors';
import { useUrlParam } from '@/lib/url-state';
import { useBusinessStore } from '@/stores/business';
import type { Task } from '@/types/api';
import { Checkbox } from '../components/Checkbox';
import { ProgressRing } from '../components/ProgressRing';
import { useLeaderHome, useLeaderTasks } from '../hooks';

/** 확인 대기는 한 번에 받는다. 시안에 페이지 이동이 없다 */
const PAGE_SIZE = 100;

const heading = 'self-start border-b border-black dark:border-greyscale-50 pb-1 text-lg font-bold leading-6 text-zinc-900 dark:text-greyscale-50';

/**
 * 리더 홈 (시안 기준): 과정별 진행률 + 확인 대기 목록. 처리 기록 서랍은 레이아웃에 있다.
 * 확인 버튼·체크박스는 줄의 `canConfirm`을 따른다(다른 영역을 보기만 하는 줄은 끈다).
 */
export function LeaderHomePage() {
  const business = useBusinessStore((s) => s.business) ?? undefined;
  const [, setTaskParam] = useUrlParam('task');
  const home = useLeaderHome(business);
  const tasks = useLeaderTasks({ scope: 'leader', status: ['AWAITING_REVIEW'], business, size: PAGE_SIZE, sort: 'dueDate,asc' });
  const review = useReviewTask();
  const reviewMany = useReviewTasks();
  const [selected, setSelected] = useState<Set<number>>(new Set());

  const rows = tasks.data?.items ?? [];
  const selectable = rows.filter((t) => t.canConfirm);
  // 목록이 바뀌어 사라진 줄은 선택에서 뺀다
  const picked = selectable.filter((t) => selected.has(t.id)).map((t) => t.id);
  const allPicked = selectable.length > 0 && picked.length === selectable.length;

  function toggle(id: number) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  const [due, name, course] = taskColumns({ onOpen: (id) => setTaskParam(String(id)) });
  const columns: DataTableColumn<Task>[] = [
    {
      key: 'select',
      header: (
        <Checkbox
          size="sm"
          checked={allPicked}
          disabled={selectable.length === 0}
          onChange={() => setSelected(allPicked ? new Set() : new Set(selectable.map((t) => t.id)))}
          aria-label="확인할 수 있는 할 일 모두 선택"
          // 시안: 머리글 체크박스는 줄 위에서 23px
          className="relative -top-0.5 align-middle"
        />
      ),
      className: 'w-[7.7%] pl-9',
      cell: (t) => (
        <Checkbox
          checked={selected.has(t.id)}
          disabled={!t.canConfirm}
          onChange={() => toggle(t.id)}
          aria-label={`${t.name} 선택`}
          className="align-middle"
        />
      ),
    },
    { ...due, className: 'w-[21.5%] pl-0' },
    {
      ...name,
      className: 'w-[18%] pl-0',
      // 이 표에는 상태 열이 없어, 확인 필요(일정·템플릿이 바뀌어 어긋난 완료 건)는 할 일 이름 아래에 작게 (시안 없음)
      cell: (t) =>
        t.needsAttention ? (
          <div className="flex flex-col items-start gap-1">
            {name.cell(t)}
            <StatusBadge status="NEEDS_ATTENTION" size="sm" />
          </div>
        ) : (
          name.cell(t)
        ),
    },
    { ...course, className: 'pl-0' },
    {
      key: 'assignee',
      header: '담당자',
      className: 'w-[13%] pl-0',
      cell: (t) => (
        <span className="font-bold text-zinc-900 dark:text-greyscale-50">
          {t.assignees.length > 0 ? t.assignees.map((a) => a.name ?? a.email).join(', ') : '-'}
        </span>
      ),
    },
    {
      key: 'confirm',
      header: <span className="sr-only">확인</span>,
      className: 'w-[9.4%] pl-0',
      cell: (t) =>
        t.canConfirm ? (
          <button type="button" disabled={review.isPending} onClick={() => review.mutate(t.id)} className={tableActionButton}>
            확인
          </button>
        ) : null,
    },
  ];

  const bulkResult = reviewMany.data;

  return (
    <div className="flex flex-col">
      <section aria-labelledby="progress-heading" className="flex flex-col">
        <h1 id="progress-heading" className={heading}>
          과정별 진행률
        </h1>
        {/* 시안: 진행률 고리는 제목 위에서 61px */}
        <div className="mt-[32px] min-h-[196px]">
          {home.isPending ? (
            <LoadingState label="진행률을 불러오는 중" rows={2} />
          ) : home.isError ? (
            <ErrorState title="진행률을 불러오지 못했어요." onRetry={() => void home.refetch()} />
          ) : home.data.courseProgress.length === 0 ? (
            <EmptyState title="진행 중인 과정이 없어요." />
          ) : (
            <ul className="flex gap-8 overflow-x-auto pb-2 lg:gap-[121px] lg:pl-[87px]">
              {home.data.courseProgress.map((c) => (
                <li key={c.courseId}>
                  <Link
                    to={`${paths.courses}?course=${c.courseId}`}
                    className="block rounded-lg focus-visible:outline-2 focus-visible:outline-orange-600"
                  >
                    <ProgressRing value={c.progress} label={c.name} />
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </div>
      </section>

      {/* 시안: 「확인 대기」 제목은 카드 위에서 379px, 표는 제목 위에서 41px.
          줄 높이를 제목 높이(28px)로 고정해 일괄 확인 버튼(시안에 없음)이 있어도 위치가 같다 */}
      <section aria-labelledby="review-heading" className="mt-[66px] flex flex-col">
        <div className="flex h-7 flex-wrap items-center justify-between gap-4">
          <h2 id="review-heading" className={heading}>
            확인 대기
          </h2>
          {selectable.length > 0 && (
            <button
              type="button"
              disabled={picked.length === 0 || reviewMany.isPending}
              onClick={() => reviewMany.mutate(picked, { onSuccess: () => setSelected(new Set()) })}
              className="rounded-lg bg-orange-600 px-4 py-2 text-xs font-semibold leading-4 text-white cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
            >
              선택 확인 ({picked.length})
            </button>
          )}
        </div>

        {(review.isError || reviewMany.isError) && (
          <p role="alert" className="mt-2 text-base font-medium text-red-800 dark:text-red-300">
            {(review.error ?? reviewMany.error) instanceof ApiError
              ? (review.error ?? reviewMany.error)?.message
              : '확인하지 못했어요. 잠시 뒤 다시 시도해 주세요.'}
          </p>
        )}
        {bulkResult && (
          <p role="status" className="mt-2 text-base font-medium text-zinc-600 dark:text-greyscale-400">
            {bulkResult.succeeded.length}건 확인했어요.
            {bulkResult.failed.length > 0 && ` ${bulkResult.failed.length}건은 확인하지 못했어요.`}
          </p>
        )}

        <div className="mt-[13px]">
          {tasks.isPending ? (
            <LoadingState label="확인 대기를 불러오는 중" />
          ) : tasks.isError ? (
            <ErrorState title="확인 대기 목록을 불러오지 못했어요." onRetry={() => void tasks.refetch()} />
          ) : rows.length === 0 ? (
            <EmptyState title="확인할 할 일이 없어요." />
          ) : (
            <DataTable className="table-fixed" caption="확인 대기 목록" columns={columns} rows={rows} getRowKey={(t) => t.id} />
          )}
        </div>
      </section>
    </div>
  );
}
