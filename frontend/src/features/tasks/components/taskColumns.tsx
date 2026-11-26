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
      // 시안: 머리글 글자는 날짜보다 3px 오른쪽 (담당자 홈·과정별 할 일·리더 홈 공통)
      header: <span className="pl-[3px]">마감일 (수정 사유)</span>,
      className: 'w-[24%] pl-10',
      // 시안: 날짜는 줄 위에서 15px에 고정하고, 당긴 사유 칩은 그 아래로 내려 붙는다(칩이 있어도 날짜 위치가 같음).
      // 칩까지 49px라 64px 줄을 넘지 않게 아래 여백을 없애고 1px 겹친다(시안도 1px 넘침)
      cellClassName: 'align-top pt-[15px] pb-0',
      cell: (t) => <DueDate dueDate={t.dueDate} rawDate={t.rawDate} shiftReason={t.shiftReason} emptyLabel="상시" className="-mb-px" />,
    },
    {
      key: 'name',
      header: '할 일 항목',
      className: 'w-[18%] pl-0',
      cell: (t) => (
        <div className="flex flex-col items-start gap-0.5">
          {onOpen ? (
            <button
              type="button"
              onClick={() => onOpen(t.id)}
              className="text-left font-bold text-zinc-900 dark:text-greyscale-50 cursor-pointer hover:underline focus-visible:outline-2 focus-visible:outline-orange-600"
            >
              {t.name}
            </button>
          ) : (
            <span className="font-bold text-zinc-900 dark:text-greyscale-50">{t.name}</span>
          )}
          {/* 공통 업무를 누가 맡았으면 이름 아래 작게 (시안 없음 — 열은 그대로 두기로 함) */}
          {t.area === null && t.owner && (
            <span className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">
              맡은 사람: {t.owner.name ?? t.owner.email}
            </span>
          )}
        </div>
      ),
    },
    {
      key: 'course',
      header: '과정명/회차',
      className: 'pl-0',
      cell: (t) => <span className="font-medium text-neutral-700 dark:text-greyscale-300">{t.courseName}</span>,
    },
    {
      key: 'status',
      // 시안: 머리글 글자가 상태 배지 시작보다 19px 오른쪽 (담당자 홈·과정별 할 일 시안 공통)
      header: <span className="pl-[19px]">상태</span>,
      className: 'w-[14%] pl-0',
      // align-top: 글자 기준선 정렬로 1px 내려가는 것을 막는다 (시안: 줄 위 16px)
      // 확인 필요(일정·템플릿이 바뀌어 어긋난 완료 건)는 상태 배지 아래에 작게 (시안 없음). 없는 줄은 위치가 그대로다
      cell: (t) =>
        t.needsAttention ? (
          <div className="flex flex-col items-start gap-1 align-top">
            <StatusBadge status={t.status} />
            <StatusBadge status="NEEDS_ATTENTION" size="sm" />
          </div>
        ) : (
          <StatusBadge status={t.status} className="align-top" />
        ),
    },
  ];
}

/** 표 마지막 열의 주황 버튼 (완료·열기) */
export const tableActionButton =
  'rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
