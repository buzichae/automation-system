import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useAreas, useOrgUnits } from '@/features/admin/master';
import { ApiError } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import type { Role, RoleAssignment, User } from '@/types/api';
import { REJECT_REASON_MAX, USER_NAME_MAX } from '../api';
import { useApproveUser, useCreateUser, useRejectUser } from '../hooks';
import { ROLE_LABEL } from '../labels';

/** create: 사용자 미리 등록(승인과 같은 값 + 이메일, 바로 활성) */
export type UserDecision = { kind: 'approve' | 'reject'; user: User } | { kind: 'create'; user: null };

type UserDecisionDialogProps = {
  /** null이면 닫힘 */
  decision: UserDecision | null;
  onDone: (message: string) => void;
  onClose: () => void;
};

type LeaderScope = 'ORG_UNIT' | 'AREA';

const label = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-stone-400';
const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-stone-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600';
const button = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
const GRANTABLE: Role[] = ['ASSIGNEE', 'LEADER', 'ADMIN'];

function Field({ id, title, children }: { id: string; title: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className={label}>
        {title}
      </label>
      {children}
    </div>
  );
}

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
}

/**
 * 관리자 승인·거절·미리 등록 팝업 (시안 없음 — 템플릿 수정 팝업과 같은 모양).
 * 승인: 이름(필수, 가입 때 받은 이름이 기본값) · 역할 하나 · 소속 조직 단위(필수) · 영역(한 사람당 하나까지) · 리더면 범위.
 * 거절: 사유(필수, 리더 승인 화면·서버와 같음). 비어 있으면 거절 버튼을 끈다.
 * 미리 등록: 승인과 같은 값 + 이메일. 등록하면 승인 없이 바로 활성이다(운영 측 11/16 답변).
 */
export function UserDecisionDialog({ decision, onDone, onClose }: UserDecisionDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (decision && !dialog.open) dialog.showModal();
    if (!decision && dialog.open) dialog.close();
  }, [decision]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="user-decision-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-zinc-900 text-black dark:text-stone-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {decision && <DecisionForm key={`${decision.kind}-${decision.user?.id ?? 'new'}`} decision={decision} onDone={onDone} onClose={onClose} />}
    </dialog>
  );
}

function DecisionForm({ decision, onDone, onClose }: { decision: UserDecision } & Omit<UserDecisionDialogProps, 'decision'>) {
  const { kind, user } = decision;
  const orgUnits = useOrgUnits();
  const areas = useAreas();
  const approve = useApproveUser();
  const reject = useRejectUser();
  const create = useCreateUser();

  const orgOptions = (orgUnits.data?.items ?? []).filter((o) => o.active).map((o) => o.name);
  const areaOptions = (areas.data?.items ?? []).filter((a) => a.active).map((a) => a.name);

  const [email, setEmail] = useState('');
  const [name, setName] = useState(user?.name ?? '');
  const [role, setRole] = useState<Role>('ASSIGNEE');
  const [orgUnit, setOrgUnit] = useState('');
  const [area, setArea] = useState('');
  const [leaderScope, setLeaderScope] = useState<LeaderScope>('ORG_UNIT');
  const [reason, setReason] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  const pending = approve.isPending || reject.isPending || create.isPending;
  const serverError = approve.error ?? reject.error ?? create.error;
  const error = localError ?? (serverError ? errorText(serverError) : null);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (kind === 'reject') {
      if (!user) return;
      reject.mutate({ id: user.id, reason: reason.trim() }, { onSuccess: (res) => onDone(`${res.user.email} 계정을 거절했어요.`) });
      return;
    }
    if (kind === 'create' && !/^[^s@]+@[^s@]+$/.test(email.trim())) return setLocalError('이메일을 바르게 입력해 주세요.');
    if (!name.trim()) return setLocalError('이름을 입력해 주세요.');
    if (!orgUnit) return setLocalError('소속 조직 단위를 골라 주세요.');
    if (role === 'LEADER' && leaderScope === 'AREA' && !area) return setLocalError('리더가 맡을 영역을 골라 주세요.');
    const roles: RoleAssignment[] =
      role === 'ADMIN'
        ? [{ role, scopeType: 'ALL', scopeValue: null }]
        : role === 'LEADER'
          ? [{ role, scopeType: leaderScope, scopeValue: leaderScope === 'ORG_UNIT' ? orgUnit : area }]
          : [{ role, scopeType: null, scopeValue: null }];
    const input = { name: name.trim(), roles, orgUnit, areas: area ? [area] : [] };
    if (kind === 'create') {
      create.mutate(
        { ...input, email: email.trim() },
        { onSuccess: (res) => onDone(`${res.user.email} 계정을 등록했어요. 승인 없이 바로 로그인할 수 있어요. 연결된 과정 담당 자리: ${res.linkedCourseCount}개`) },
      );
      return;
    }
    if (!user) return;
    approve.mutate(
      { id: user.id, ...input },
      { onSuccess: (res) => onDone(`${res.user.email} 계정을 승인했어요. 연결된 과정 담당 자리: ${res.linkedCourseCount}개`) },
    );
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-2.5 px-[34px] pb-[30px] pt-[27px]">
      <h2 id="user-decision-title" className="text-lg font-bold leading-7">
        {kind === 'create' ? '사용자 미리 등록' : `${kind === 'approve' ? '가입 승인' : '가입 거절'}, ${user.email}`}
      </h2>

      {kind !== 'reject' ? (
        <>
          {kind === 'create' && (
            <Field id="decision-email" title="이메일 (필수)">
              <input id="decision-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} maxLength={255} autoComplete="off" className={field} />
            </Field>
          )}
          <Field id="decision-name" title="이름 (필수)">
            <input id="decision-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={USER_NAME_MAX} className={field} />
          </Field>
          <Field id="decision-role" title="역할">
            <select id="decision-role" value={role} onChange={(e) => setRole(e.target.value as Role)} className={cn(field, 'cursor-pointer')}>
              {GRANTABLE.map((r) => (
                <option key={r} value={r}>
                  {ROLE_LABEL[r]}
                </option>
              ))}
            </select>
          </Field>
          <Field id="decision-org" title="소속 조직 단위 (필수)">
            <select id="decision-org" value={orgUnit} onChange={(e) => setOrgUnit(e.target.value)} className={cn(field, 'cursor-pointer')}>
              <option value="">선택</option>
              {orgOptions.map((o) => (
                <option key={o} value={o}>
                  {o}
                </option>
              ))}
            </select>
          </Field>
          <Field id="decision-area" title="소속 영역 (선택, 하나)">
            <select id="decision-area" value={area} onChange={(e) => setArea(e.target.value)} className={cn(field, 'cursor-pointer')}>
              <option value="">없음</option>
              {areaOptions.map((a) => (
                <option key={a} value={a}>
                  {a}
                </option>
              ))}
            </select>
          </Field>
          {role === 'LEADER' && (
            <Field id="decision-scope" title="리더 범위">
              <select id="decision-scope" value={leaderScope} onChange={(e) => setLeaderScope(e.target.value as LeaderScope)} className={cn(field, 'cursor-pointer')}>
                <option value="ORG_UNIT">고른 조직 단위 전체</option>
                <option value="AREA">고른 영역</option>
              </select>
            </Field>
          )}
        </>
      ) : (
        <Field id="decision-reason" title="거절 사유 (필수)">
          <input id="decision-reason" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={REJECT_REASON_MAX} required className={field} />
        </Field>
      )}

      {error && (
        <p role="alert" className="text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      <div className="mt-2.5 flex justify-end gap-2">
        <button type="button" onClick={onClose} className={cn(button, 'bg-slate-50 dark:bg-zinc-800 text-zinc-900 dark:text-stone-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-zinc-600')}>
          취소
        </button>
        <button type="submit" disabled={pending || (kind === 'reject' && reason.trim() === '')} className={cn(button, kind === 'reject' ? 'bg-zinc-600 text-white' : 'bg-orange-600 text-white')}>
          {kind === 'create' ? '등록' : kind === 'approve' ? '승인' : '거절'}
        </button>
      </div>
    </form>
  );
}
