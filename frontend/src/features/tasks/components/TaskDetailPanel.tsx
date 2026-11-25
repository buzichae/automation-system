import { X } from 'lucide-react';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { StatusBadge } from '@/components/common/StatusBadge';
import { ApiError } from '@/lib/api/errors';
import { weekdayLabel } from '@/lib/date';
import { useUrlParam } from '@/lib/url-state';
import { cn } from '@/lib/utils';
import type { Person, TaskDetail, TaskLogAction } from '@/types/api';
import {
  useAddTaskMemo,
  useAssignTaskOwner,
  useCancelTask,
  useCancelTaskReview,
  useClaimTask,
  useCompleteTask,
  useReleaseTaskClaim,
  useResolveTaskAttention,
  useReviewTask,
  useTaskDetail,
} from '../hooks';

const ACTION_LABEL: Record<TaskLogAction, string> = {
  COMPLETE: '완료',
  CANCEL: '완료 취소',
  REVIEW: '리더 확인',
  REVIEW_CANCEL: '확인 취소',
  MEMO: '메모',
  ATTENTION_RESOLVE: '확인 필요 해결',
};

/** "2026-10-20T13:00:00" → "2026-10-20 13:00" (시간대 변환 없이 문자열만 다듬는다) */
function formatDateTime(value: string) {
  return value.replace('T', ' ').slice(0, 16);
}

function personName(person: Person) {
  return person.name ?? person.email;
}

const primaryButton =
  'rounded-lg bg-orange-600 px-4 py-2 text-xs font-semibold leading-4 text-white cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
const secondaryButton =
  'rounded-lg px-4 py-2 text-xs font-semibold leading-4 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600 cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600';
const errorText = (error: unknown) =>
  error instanceof ApiError ? error.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';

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
      className="my-auto ml-auto mr-4 md:mr-[44px] h-[995px] max-h-[calc(100vh-2rem)] w-[502px] max-w-[calc(100vw-2rem)] overflow-hidden rounded-xl bg-white dark:bg-brand-dark-card text-zinc-900 dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-transparent backdrop:backdrop-blur-[2px]"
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
        <div className="h-px bg-gray-300 dark:bg-greyscale-700" />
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
  const resolve = useResolveTaskAttention();
  const mutations = [complete, addMemo, cancel, review, cancelReview, resolve];
  const pending = mutations.some((m) => m.isPending);
  const failed = mutations.find((m) => m.isError);

  const { permissions: p } = task;
  const isAlways = task.status === 'ALWAYS';
  // 영역이 없는 할 일 = 공통 업무 (맡기 대상)
  const isCommon = task.area === null;
  const trimmed = memo.trim();
  const clearMemo = { onSuccess: () => setMemo('') };

  const infoRows: [string, ReactNode][] = [
    ['마감일', task.dueDate ? `${task.dueDate} (${weekdayLabel(task.dueDate)})` : '상시'],
    ...(task.shiftReason && task.rawDate ? ([['원래 날짜', `${task.rawDate} (${task.shiftReason})`]] as [string, ReactNode][]) : []),
    ['과정', task.courseName],
    ['업무 단계', task.stage],
    ['영역', task.area ?? '공통'],
    // 시안(11/22): 공통 업무는 「담당자」 줄에 맡은 사람(이름 (이메일)), 아무도 안 맡았으면 「없음」
    [
      '담당자',
      isCommon
        ? task.owner
          ? task.owner.name
            ? `${task.owner.name} (${task.owner.email})`
            : task.owner.email
          : '없음'
        : task.assignees.length > 0
          ? task.assignees.map(personName).join(', ')
          : '-',
    ],
    ...(task.system ? ([['처리 시스템', task.system]] as [string, ReactNode][]) : []),
    ...(task.linkedDocument ? ([['연결 문서', task.linkedDocument.title]] as [string, ReactNode][]) : []),
  ];

  const primary = primaryButton;
  const secondary = secondaryButton;

  return (
    // 시안: 내용 너비 384px(w-96)이고 패널 오른쪽은 비워 둔다
    <div className="flex w-96 max-w-full flex-col">
      <header className="flex flex-col items-start gap-1.5">
        {task.needsAttention ? (
          <div className="flex items-center gap-1.5">
            <StatusBadge status={task.status} />
            <StatusBadge status="NEEDS_ATTENTION" />
          </div>
        ) : (
          <StatusBadge status={task.status} />
        )}
        {/* 시안: 제목과 요약 줄은 간격 없이 붙어 있다 */}
        <div className="flex flex-col">
          <h2 className="text-lg font-bold leading-7">
            {task.name}
            {task.cycleNo > 0 && ` / ${task.cycleNo}회차`}
          </h2>
          <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">
            {task.courseName} · {task.stage}
          </p>
        </div>
      </header>

      {/* 시안: 구분선은 패널 위에서 171px (머리 아래 29px) */}
      <div className="mt-[29px] h-px bg-gray-300 dark:bg-greyscale-700" />

      <Section title="마감 기간 및 정보" className="mt-10">
        <dl className="flex flex-col gap-3 text-xs font-semibold leading-5">
          {infoRows.map(([label, value]) => (
            <div key={label} className="flex items-start gap-9">
              <dt className="w-16 shrink-0 text-zinc-600 dark:text-greyscale-400">{label}</dt>
              <dd className="min-w-0 break-words">{value}</dd>
            </div>
          ))}
        </dl>
        {isCommon && (p.canClaim || p.canReleaseClaim || p.canAssignOwner) && <OwnerControls task={task} />}
      </Section>

      {/* 확인 필요 해결도 메모(선택)를 같이 남길 수 있어 같은 칸을 쓴다 */}
      {(p.canMemo || p.canResolveAttention) && (
        // 시안: 정보 묶음과 메모 사이 20px
        <Section title="메모" className="mt-5 gap-1.5">
          <div className="flex flex-col gap-[3px]">
            <label htmlFor="task-memo" className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">
              {isAlways ? '(필수 입력)' : '(선택 입력)'}
            </label>
            <textarea
              id="task-memo"
              value={memo}
              onChange={(e) => setMemo(e.target.value)}
              placeholder="처리 내용이나 비고 사항을 남기세요"
              className="h-16 resize-none rounded-lg bg-transparent px-3 py-2 text-xs font-medium leading-5 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600 placeholder:text-zinc-600 dark:placeholder:text-greyscale-400 focus-visible:outline-2 focus-visible:outline-orange-600"
            />
          </div>
        </Section>
      )}

      {(p.canComplete || p.canCancel || p.canConfirm || p.canCancelReview || p.canResolveAttention || (p.canMemo && isAlways)) && (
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
          {/* 시안 없음: 기존 버튼 모양으로 임시 구현. 완료·확인 기록은 그대로 두고 확인 필요 표시만 끈다 */}
          {p.canResolveAttention && (
            <button
              type="button"
              disabled={pending}
              onClick={() => resolve.mutate({ id: task.id, memo: trimmed || undefined }, clearMemo)}
              className={primary}
            >
              확인 필요 해결
            </button>
          )}
        </div>
      )}
      {failed && (
        <p role="alert" className="mt-2 text-right text-xs font-medium text-red-800 dark:text-red-300">
          {errorText(failed.error)}
        </p>
      )}

      {/* 시안: 메모와 처리 히스토리 사이 25px (처리 버튼은 시안에 없어 그 사이에 둠) */}
      <Section title="처리 히스토리" className="mt-[25px] gap-3.5">
        {task.logs.length === 0 ? (
          <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">아직 처리 기록이 없어요.</p>
        ) : (
          <ol className="flex flex-col">
            {task.logs.map((log) => (
              <li key={log.id} className="flex items-stretch gap-1.5">
                <div aria-hidden="true" className="flex w-2.5 shrink-0 flex-col items-center">
                  <span className="h-1 w-px bg-gray-300 dark:bg-greyscale-700" />
                  <span className="size-2.5 shrink-0 rounded-full border border-orange-600" />
                  <span className="min-h-7 w-px flex-1 bg-gray-300 dark:bg-greyscale-700" />
                </div>
                <div className="flex flex-col pb-2 text-xs leading-4">
                  <span className="font-semibold">
                    {ACTION_LABEL[log.action]}
                    <span className="font-medium text-zinc-600 dark:text-greyscale-400">
                      {' '}
                      · {log.actor.name ?? log.actor.email}
                      {log.onBehalfOf && ` (${log.onBehalfOf.name ?? log.onBehalfOf.email} 대신)`}
                    </span>
                  </span>
                  <time dateTime={log.at} className="font-medium text-zinc-600 dark:text-greyscale-400">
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

/** 시안(11/22): 정보 아래 오른쪽의 작은 버튼(글자 12px, 높이 20px) */
const ownerButton =
  'rounded-sm px-1.5 py-0.5 text-body-medium-2 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/**
 * 공통 업무 맡기 (시안 11/22): 정보 아래 오른쪽에 [맡기 취소](빨강) [내가 맡기](주황) [담당자 지정](회색).
 * 버튼은 서버가 준 canClaim · canReleaseClaim · canAssignOwner대로 보인다.
 * [담당자 지정]을 누른 뒤 고르는 화면은 시안이 없어, 버튼 아래에 고르기 칸을 펼친다(임시).
 * 지정 후보는 이 할 일의 담당자 목록(공통 업무는 과정 담당자 모두)이다.
 */
function OwnerControls({ task }: { task: TaskDetail }) {
  const { permissions: p } = task;
  const claim = useClaimTask();
  const release = useReleaseTaskClaim();
  const assign = useAssignTaskOwner();
  const [assigning, setAssigning] = useState(false);
  const [pick, setPick] = useState(task.owner?.email ?? '');
  const pending = claim.isPending || release.isPending || assign.isPending;
  const failed = [claim, release, assign].find((m) => m.isError);
  // 처리 후 응답의 맡은 사람으로 고른 값을 맞춘다 (맡기 취소 뒤 이전 사람이 남아 있지 않게)
  const syncPick = { onSuccess: (d: TaskDetail) => setPick(d.owner?.email ?? '') };

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap justify-end gap-1.5">
        {p.canReleaseClaim && (
          <button type="button" disabled={pending} onClick={() => release.mutate(task.id, syncPick)} className={cn(ownerButton, 'bg-brand-warning text-white')}>
            맡기 취소
          </button>
        )}
        {p.canClaim && (
          <button type="button" disabled={pending} onClick={() => claim.mutate(task.id, syncPick)} className={cn(ownerButton, 'bg-orange-600 text-white')}>
            내가 맡기
          </button>
        )}
        {p.canAssignOwner && (
          <button
            type="button"
            aria-expanded={assigning}
            aria-controls="task-owner-picker"
            onClick={() => setAssigning((v) => !v)}
            className={cn(ownerButton, 'bg-greyscale-300 dark:bg-greyscale-700 text-brand-black dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-greyscale-500')}
          >
            담당자 지정
          </button>
        )}
      </div>
      {p.canAssignOwner && assigning && (
        <div id="task-owner-picker" className="flex items-end justify-end gap-2">
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <label htmlFor="task-owner" className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">
              맡을 사람
            </label>
            <select
              id="task-owner"
              value={pick}
              onChange={(e) => setPick(e.target.value)}
              className="h-8 rounded-lg bg-transparent px-2 text-xs font-medium outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
            >
              <option value="">지정 안 함 (과정 담당자 모두)</option>
              {task.assignees.map((a) => (
                <option key={a.email} value={a.email}>
                  {a.name ? `${a.name} (${a.email})` : a.email}
                </option>
              ))}
            </select>
          </div>
          <button
            type="button"
            disabled={pending || pick === (task.owner?.email ?? '')}
            onClick={() => assign.mutate({ id: task.id, email: pick || null }, {
              onSuccess: (d) => {
                syncPick.onSuccess(d);
                setAssigning(false);
              },
            })}
            className={secondaryButton}
          >
            지정
          </button>
        </div>
      )}
      {failed && (
        <p role="alert" className="text-right text-xs font-medium text-red-800 dark:text-red-300">
          {errorText(failed.error)}
        </p>
      )}
    </div>
  );
}
