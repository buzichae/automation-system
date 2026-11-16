import type { DataTableColumn } from '@/components/common/DataTable';
import { DueDate } from '@/components/common/DueDate';
import { StatusBadge } from '@/components/common/StatusBadge';
import type { Task } from '@/types/api';

/**
 * 할 일 표의 공통 열 (시안 기준 너비: 마감일 24% · 할 일 18% · 과정 나머지 · 상태 14%).
 * 담당자 홈과 과정별 할 일이 같이 쓰고, 마지막 버튼 열(완료·열기)만 화면마다 붙인다.
 */
export function taskColumns(options: { onOpen?: (id: number) => void } = {}): DataTableColumn<Task>[] {
  const { onOpen } = options;
  return [
    {
      key: 'due',
      header: '마감일 (수정 사유)',
      className: 'w-[24%] pl-10',
      cell: (t) => <DueDate dueDate={t.dueDate} rawDate={t.rawDate} shiftReason={t.shiftReason} emptyLabel="상시" />,
    },
    {
      key: 'name',
      header: '할 일 항목',
      className: 'w-[18%] pl-0',
      cell: (t) =>
        onOpen ? (
          <button
            type="button"
            onClick={() => onOpen(t.id)}
            className="text-left font-bold text-zinc-900 dark:text-stone-50 cursor-pointer hover:underline focus-visible:outline-2 focus-visible:outline-orange-600"
          >
            {t.name}
          </button>
        ) : (
          <span className="font-bold text-zinc-900 dark:text-stone-50">{t.name}</span>
        ),
    },
    {
      key: 'course',
      header: '과정명/회차',
      className: 'pl-0',
      cell: (t) => <span className="font-medium text-neutral-700 dark:text-stone-300">{t.courseName}</span>,
    },
    { key: 'status', header: '상태', className: 'w-[14%] pl-0', cell: (t) => <StatusBadge status={t.status} /> },
  ];
}

/** 표 마지막 열의 주황 버튼 (완료·열기) */
export const tableActionButton =
  'rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
