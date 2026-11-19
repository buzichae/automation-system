import { useState, type FormEvent } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { tableActionButton, taskColumns } from '@/features/tasks';
import { TASK_STATUS_LABEL } from '@/lib/task-status';
import { useUrlParam } from '@/lib/url-state';
import { useBusinessStore } from '@/stores/business';
import type { Task, TaskStatus } from '@/types/api';
import { useCourses, useCourseTasks } from '../hooks';

/** 한 과정의 할 일은 보통 수십 건이라 한 번에 받는다(API 기본값과 같음) */
const PAGE_SIZE = 100;
const ALL = '';

const fieldLabel = 'text-sm font-medium leading-5 text-zinc-600 dark:text-stone-400';
const control =
  'h-9 rounded-sm bg-stone-200 dark:bg-zinc-700 text-lg font-medium leading-7 text-zinc-900 dark:text-stone-50 focus-visible:outline-2 focus-visible:outline-orange-600';

function isTaskStatus(value: string | null): value is TaskStatus {
  return value !== null && value in TASK_STATUS_LABEL;
}

/**
 * 과정별 할 일 (시안 기준). 과정·상태·검색어는 주소 쿼리(`?course=1&status=OVERDUE&q=…`)에 둔다.
 * 과정·상태는 고르면 바로, 검색어는 「적용」으로 반영한다. API에 검색 파라미터가 없어 받은 목록 안에서 거른다.
 */
export function CourseTasksPage() {
  const business = useBusinessStore((s) => s.business) ?? undefined;
  const [courseParam, setCourseParam] = useUrlParam('course');
  const [statusParam, setStatusParam] = useUrlParam('status');
  const [qParam, setQParam] = useUrlParam('q');
  const [, setTaskParam] = useUrlParam('task');
  const [draft, setDraft] = useState(qParam ?? '');

  const courses = useCourses({ business, size: PAGE_SIZE });
  const courseList = courses.data?.items ?? [];
  // 주소의 과정이 목록에 없으면(사업을 바꿨을 때 등) 첫 과정을 보인다
  const courseId = courseList.find((c) => String(c.id) === courseParam)?.id ?? courseList[0]?.id ?? null;
  const status = isTaskStatus(statusParam) ? statusParam : null;
  const tasks = useCourseTasks(courseId, { status: status ? [status] : undefined, size: PAGE_SIZE, sort: 'dueDate,asc' });

  const q = (qParam ?? '').trim();
  const rows = (tasks.data?.items ?? []).filter((t) => q === '' || t.name.includes(q));

  const columns: DataTableColumn<Task>[] = [
    ...taskColumns(),
    {
      key: 'open',
      header: <span className="sr-only">열기</span>,
      className: 'w-[9%] pl-0',
      cell: (t) => (
        <button type="button" onClick={() => setTaskParam(String(t.id))} className={tableActionButton} aria-label={`${t.name} 열기`}>
          열기
        </button>
      ),
    },
  ];

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setQParam(draft.trim() || null);
  }

  return (
    <div className="flex flex-col">
      <h1 className="self-start border-b border-black dark:border-stone-50 pb-1 text-lg font-bold leading-6 text-zinc-900 dark:text-stone-50">
        과정별 할 일
      </h1>

      {/* 시안: 제목 아래 17px에 라벨, 칸 사이 13px */}
      <form onSubmit={handleSubmit} className="mt-[17px] flex flex-wrap items-end gap-[13px]">
        <div className="flex flex-col">
          <label htmlFor="course-filter" className={fieldLabel}>
            과정
          </label>
          <select
            id="course-filter"
            value={courseId ?? ''}
            onChange={(e) => setCourseParam(e.target.value)}
            disabled={courseList.length === 0}
            className={`${control} max-w-[28rem] pl-2 pr-0.5 cursor-pointer`}
          >
            {courseList.map((c) => (
              <option key={c.id} value={c.id}>
                {c.externalKey} • {c.name}
              </option>
            ))}
          </select>
        </div>
        <div className="flex flex-col">
          <label htmlFor="status-filter" className={fieldLabel}>
            상태
          </label>
          <select
            id="status-filter"
            value={status ?? ALL}
            onChange={(e) => setStatusParam(e.target.value || null)}
            className={`${control} pl-2 pr-0.5 cursor-pointer`}
          >
            <option value={ALL}>전체</option>
            {(Object.keys(TASK_STATUS_LABEL) as TaskStatus[]).map((s) => (
              <option key={s} value={s}>
                {TASK_STATUS_LABEL[s]}
              </option>
            ))}
          </select>
        </div>
        <div className="flex flex-col">
          <label htmlFor="task-search" className={fieldLabel}>
            검색
          </label>
          <input
            id="task-search"
            type="search"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            placeholder="할 일 이름"
            className={`${control} w-48 px-2 placeholder:text-stone-500`}
          />
        </div>
        <button
          type="submit"
          className="h-9 rounded-sm bg-orange-600 px-2 py-1 text-lg font-medium leading-7 text-slate-50 cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          적용
        </button>
      </form>

      <div className="mt-[108px]">
        {courses.isPending ? (
          <LoadingState label="과정을 불러오는 중" />
        ) : courses.isError ? (
          <ErrorState title="과정 목록을 불러오지 못했어요." onRetry={() => void courses.refetch()} />
        ) : courseId === null ? (
          <EmptyState title="볼 수 있는 과정이 없어요." />
        ) : tasks.isPending ? (
          <LoadingState label="할 일을 불러오는 중" />
        ) : tasks.isError ? (
          <ErrorState title="할 일을 불러오지 못했어요." onRetry={() => void tasks.refetch()} />
        ) : rows.length === 0 ? (
          <EmptyState title={q || status ? '조건에 맞는 할 일이 없어요.' : '이 과정에는 할 일이 없어요.'} />
        ) : (
          <DataTable className="table-fixed" caption="과정별 할 일 목록" columns={columns} rows={rows} getRowKey={(t) => t.id} />
        )}
      </div>
    </div>
  );
}
