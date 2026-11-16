import { X } from 'lucide-react';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { StatusBadge } from '@/components/common/StatusBadge';
import { ApiError } from '@/lib/api/errors';
import { weekdayLabel } from '@/lib/date';
import { useUrlParam } from '@/lib/url-state';
import { cn } from '@/lib/utils';
import type { TaskDetail, TaskLogAction } from '@/types/api';
import { useAddTaskMemo, useCancelTask, useCancelTaskReview, useCompleteTask, useReviewTask, useTaskDetail } from '../hooks';

const ACTION_LABEL: Record<TaskLogAction, string> = {
  COMPLETE: '완료',
  CANCEL: '완료 취소',
  REVIEW: '리더 확인',
  REVIEW_CANCEL: '확인 취소',
  MEMO: '메모',
};

/** "2026-10-20T13:00:00" → "2026-10-20 13:00" (시간대 변환 없이 문자열만 다듬는다) */
function formatDateTime(value: string) {
  return value.replace('T', ' ').slice(0, 16);
}

/**
 * 할 일 상세 패널 (시안 기준). 주소 쿼리 `?task=123`으로 열리고, 뒤 화면을 흐리게 덮는 모달이다.
 * 처리 버튼은 시안에 없어 메모 아래에 두었고, 표시 여부는 서버가 준 `permissions`를 따른다.
 */
export function TaskDetailPanel() {
  const [taskParam, setTaskParam] = useUrlParam('task');
  const taskId = taskParam !== null && /^\d+$/.test(taskParam) ? Number(taskParam) : null;
  const dialogRef = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;
    if (taskId !== null && !dialog.open) dialog.showModal();
    if (taskId === null && dialog.open) dialog.close();
  }, [taskId]);

  // 닫기는 주소의 ?task를 지우는 것으로 하고, 대화상자는 위 effect가 주소를 따라 닫는다
  const close = () => setTaskParam(null);

  return (
    <dialog
      ref={dialogRef}
      aria-label="할 일 상세"
      onCancel={(e) => {
        // Esc: 브라우저가 직접 닫지 않게 막고 주소로 닫는다
        e.preventDefault();
        close();
      }}
      onClose={close}
      // 패널 바깥(흐린 배경)을 누르면 닫는다
      onClick={(e) => e.target === e.currentTarget && close()}
      className="my-auto ml-auto mr-[44px] h-[995px] max-h-[calc(100vh-2rem)] w-[502px] max-w-[calc(100vw-2rem)] overflow-hidden rounded-xl bg-white dark:bg-zinc-900 text-zinc-900 dark:text-stone-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-transparent backdrop:backdrop-blur-[2px]"
    >
      {taskId !== null && <PanelBody key={taskId} taskId={taskId} onClose={close} />}
    </dialog>
  );
}

function PanelBody({ taskId, onClose }: { taskId: number; onClose: () => void }) {
  const detail = useTaskDetail(taskId);

  return (
    <div className="relative h-full overflow-y-auto px-[27px] pb-10 pt-16">
      <button
        type="button"
        onClick={onClose}
        aria-label="상세 닫기"
        className="absolute right-[11px] top-[11px] flex size-6 items-center justify-center rounded-sm cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
      >
        <X aria-hidden="true" className="size-4" />
      </button>
      {detail.isPending ? (
        <LoadingState label="할 일 상세를 불러오는 중" rows={4} />
      ) : detail.isError ? (
        <ErrorState
          title={detail.error instanceof ApiError && detail.error.status === 404 ? '할 일을 찾을 수 없어요.' : '할 일 상세를 불러오지 못했어요.'}
          onRetry={() => void detail.refetch()}
        />
      ) : (
        <DetailContent task={detail.data} />
      )}
    </div>
  );
}

function Section({ title, children, className }: { title: string; children: ReactNode; className?: string }) {
  return (
    <section className={cn('flex flex-col gap-3', className)}>
      <div className="flex flex-col gap-1.5">
        <h3 className="text-xs font-semibold leading-5">{title}</h3>
        <div className="h-px bg-gray-300 dark:bg-zinc-700" />
      </div>
      {children}
    </section>
  );
}

function DetailContent({ task }: { task: TaskDetail }) {
  const [memo, setMemo] = useState('');
  const complete = useCompleteTask();
  const addMemo = useAddTaskMemo();
  const cancel = useCancelTask();
  const review = useReviewTask();
  const cancelReview = useCancelTaskReview();
  const mutations = [complete, addMemo, cancel, review, cancelReview];
  const pending = mutations.some((m) => m.isPending);
  const failed = mutations.find((m) => m.isError);

  const { permissions: p } = task;
  const isAlways = task.status === 'ALWAYS';
  const trimmed = memo.trim();
  const clearMemo = { onSuccess: () => setMemo('') };

  const infoRows: [string, ReactNode][] = [
    ['마감일', task.dueDate ? `${task.dueDate} (${weekdayLabel(task.dueDate)})` : '상시'],
    ...(task.shiftReason && task.rawDate ? ([['원래 날짜', `${task.rawDate} (${task.shiftReason})`]] as [string, ReactNode][]) : []),
    ['과정', task.courseName],
    ['업무 단계', task.stage],
    ['영역', task.area],
    ['담당자', task.assignees.length > 0 ? task.assignees.map((a) => a.name ?? a.email).join(', ') : '-'],
    ...(task.system ? ([['처리 시스템', task.system]] as [string, ReactNode][]) : []),
    ...(task.linkedDocument ? ([['연결 문서', task.linkedDocument.title]] as [string, ReactNode][]) : []),
  ];

  const primary = 'rounded-lg bg-orange-600 px-4 py-2 text-xs font-semibold leading-4 text-white cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
  const secondary = 'rounded-lg px-4 py-2 text-xs font-semibold leading-4 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-zinc-600 cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600';

  return (
    <div className="flex flex-col">
      <header className="flex flex-col items-start gap-1.5">
        <StatusBadge status={task.status} />
        <h2 className="text-lg font-bold leading-7">
          {task.name}
          {task.cycleNo > 0 && ` / ${task.cycleNo}회차`}
        </h2>
        <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-stone-400">
          {task.courseName} · {task.stage}
        </p>
      </header>

      <div className="mt-6 h-px bg-gray-300 dark:bg-zinc-700" />

      <Section title="마감 기간 및 정보" className="mt-10">
        <dl className="flex flex-col gap-3 text-xs font-semibold leading-5">
          {infoRows.map(([label, value]) => (
            <div key={label} className="flex items-start gap-9">
              <dt className="w-16 shrink-0 text-zinc-600 dark:text-stone-400">{label}</dt>
              <dd className="min-w-0 break-words">{value}</dd>
            </div>
          ))}
        </dl>
      </Section>

      {p.canMemo && (
        <Section title="메모" className="mt-10 gap-1.5">
          <div className="flex flex-col gap-[3px]">
            <label htmlFor="task-memo" className="text-xs font-medium leading-4 text-zinc-600 dark:text-stone-400">
              {isAlways ? '(필수 입력)' : '(선택 입력)'}
            </label>
            <textarea
              id="task-memo"
              value={memo}
              onChange={(e) => setMemo(e.target.value)}
              placeholder="처리 내용이나 비고 사항을 남기세요"
              className="h-16 resize-none rounded-lg bg-transparent px-3 py-2 text-xs font-medium leading-5 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-zinc-600 placeholder:text-zinc-600 dark:placeholder:text-stone-400 focus-visible:outline-2 focus-visible:outline-orange-600"
            />
          </div>
        </Section>
      )}

      {(p.canComplete || p.canCancel || p.canConfirm || p.canCancelReview || (p.canMemo && isAlways)) && (
        <div className="mt-4 flex flex-wrap justify-end gap-2">
          {p.canCancel && (
            <button type="button" disabled={pending} onClick={() => cancel.mutate(task.id)} className={secondary}>
              완료 취소
            </button>
          )}
          {p.canCancelReview && (
            <button type="button" disabled={pending} onClick={() => cancelReview.mutate(task.id)} className={secondary}>
              확인 취소
            </button>
          )}
          {p.canMemo && isAlways && (
            <button
              type="button"
              disabled={pending || trimmed === ''}
              onClick={() => addMemo.mutate({ id: task.id, memo: trimmed }, clearMemo)}
              className={primary}
            >
              메모 남기기
            </button>
          )}
          {p.canComplete && (
            <button
              type="button"
              disabled={pending}
              onClick={() => complete.mutate({ id: task.id, memo: trimmed || undefined }, clearMemo)}
              className={primary}
            >
              완료
            </button>
          )}
          {p.canConfirm && (
            <button type="button" disabled={pending} onClick={() => review.mutate(task.id)} className={primary}>
              확인
            </button>
          )}
        </div>
      )}
      {failed && (
        <p role="alert" className="mt-2 text-right text-xs font-medium text-red-800 dark:text-red-300">
          {failed.error instanceof ApiError ? failed.error.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.'}
        </p>
      )}

      <Section title="처리 히스토리" className="mt-10 gap-3.5">
        {task.logs.length === 0 ? (
          <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-stone-400">아직 처리 기록이 없어요.</p>
        ) : (
          <ol className="flex flex-col">
            {task.logs.map((log) => (
              <li key={log.id} className="flex items-stretch gap-1.5">
                <div aria-hidden="true" className="flex w-2.5 shrink-0 flex-col items-center">
                  <span className="h-1 w-px bg-gray-300 dark:bg-zinc-700" />
                  <span className="size-2.5 shrink-0 rounded-full border border-orange-600" />
                  <span className="min-h-7 w-px flex-1 bg-gray-300 dark:bg-zinc-700" />
                </div>
                <div className="flex flex-col pb-2 text-xs leading-4">
                  <span className="font-semibold">
                    {ACTION_LABEL[log.action]}
                    <span className="font-medium text-zinc-600 dark:text-stone-400">
                      {' '}
                      · {log.actor.name ?? log.actor.email}
                      {log.onBehalfOf && ` (${log.onBehalfOf.name ?? log.onBehalfOf.email} 대신)`}
                    </span>
                  </span>
                  <time dateTime={log.at} className="font-medium text-zinc-600 dark:text-stone-400">
                    {formatDateTime(log.at)}
                  </time>
                  {log.memo && <span className="mt-0.5 font-medium whitespace-pre-line">{log.memo}</span>}
                </div>
              </li>
            ))}
          </ol>
        )}
      </Section>
    </div>
  );
}
