import { useId, useState, type FormEvent } from 'react';
import type { Area, OrgUnit, Role, RoleAssignment, User } from '@/types/api';
import type { ApproveInput } from '../api';
import { ROLE_LABEL } from '../labels';
import { ActionDialog } from './ActionDialog';

type ApproveDialogProps = {
  user: User | null;
  orgUnits: OrgUnit[];
  areas: Area[];
  /** 리더는 관리자 역할을 줄 수 없다 */
  grantableRoles: Role[];
  pending: boolean;
  error: string | null;
  onSubmit: (input: ApproveInput) => void;
  onClose: () => void;
};

type LeaderScope = 'ORG_UNIT' | 'AREA';

const FIELD =
  'h-9 rounded-lg border border-stone-300 bg-white px-2 text-sm text-zinc-900 focus-visible:outline-2 focus-visible:outline-orange-600';
const LABEL = 'text-xs font-medium text-stone-500 dark:text-stone-400';

function toRoles(role: Role, leaderScope: LeaderScope, orgUnit: string, area: string): RoleAssignment[] {
  if (role === 'LEADER') {
    return [{ role, scopeType: leaderScope, scopeValue: leaderScope === 'ORG_UNIT' ? orgUnit : area }];
  }
  if (role === 'ADMIN') return [{ role, scopeType: 'ALL', scopeValue: null }];
  return [{ role, scopeType: null, scopeValue: null }];
}

/** 가입 승인: 소속 조직 단위·영역과 역할을 지정한다. 대상이 바뀌면 입력이 초기화되도록 key로 다시 만든다. */
export function ApproveDialog({ user, orgUnits, areas, grantableRoles, pending, error, onSubmit, onClose }: ApproveDialogProps) {
  return (
    <ActionDialog open={user !== null} title={user ? `가입 승인 · ${user.email}` : '가입 승인'} onClose={onClose}>
      {user && (
        <ApproveForm key={user.id} orgUnits={orgUnits} areas={areas} grantableRoles={grantableRoles}
                     pending={pending} error={error} onSubmit={onSubmit} onClose={onClose} />
      )}
    </ActionDialog>
  );
}

type ApproveFormProps = Omit<ApproveDialogProps, 'user'>;

function ApproveForm({ orgUnits, areas, grantableRoles, pending, error, onSubmit, onClose }: ApproveFormProps) {
  const roleId = useId();
  const orgId = useId();
  const areaId = useId();
  const scopeId = useId();
  const errId = useId();

  const [role, setRole] = useState<Role>(grantableRoles[0] ?? 'ASSIGNEE');
  const [orgUnit, setOrgUnit] = useState('');
  const [area, setArea] = useState('');
  const [leaderScope, setLeaderScope] = useState<LeaderScope>('ORG_UNIT');
  const [localError, setLocalError] = useState<string | null>(null);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (!orgUnit) return setLocalError('소속 조직 단위를 선택해 주세요.');
    if (role === 'LEADER' && leaderScope === 'AREA' && !area) return setLocalError('리더 담당 영역을 선택해 주세요.');
    setLocalError(null);
    onSubmit({ roles: toRoles(role, leaderScope, orgUnit, area), orgUnit, areas: area ? [area] : [] });
  }

  const shownError = localError ?? error;

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <label htmlFor={roleId} className={LABEL}>역할</label>
        <select id={roleId} value={role} onChange={(e) => setRole(e.target.value as Role)} className={FIELD}>
          {grantableRoles.map((r) => <option key={r} value={r}>{ROLE_LABEL[r]}</option>)}
        </select>
      </div>

      <div className="flex flex-col gap-1">
        <label htmlFor={orgId} className={LABEL}>소속 조직 단위</label>
        <select id={orgId} value={orgUnit} onChange={(e) => setOrgUnit(e.target.value)} className={FIELD} aria-describedby={errId}>
          <option value="">선택</option>
          {orgUnits.map((o) => <option key={o.id} value={o.name}>{o.name}</option>)}
        </select>
      </div>

      <div className="flex flex-col gap-1">
        <label htmlFor={areaId} className={LABEL}>소속 영역 (선택)</label>
        <select id={areaId} value={area} onChange={(e) => setArea(e.target.value)} className={FIELD}>
          <option value="">없음</option>
          {areas.map((a) => <option key={a.id} value={a.name}>{a.name}</option>)}
        </select>
      </div>

      {role === 'LEADER' && (
        <div className="flex flex-col gap-1">
          <label htmlFor={scopeId} className={LABEL}>리더 범위</label>
          <select id={scopeId} value={leaderScope} onChange={(e) => setLeaderScope(e.target.value as LeaderScope)} className={FIELD}>
            <option value="ORG_UNIT">선택한 조직 단위 전체</option>
            <option value="AREA">선택한 영역</option>
          </select>
        </div>
      )}

      <p id={errId} role="alert" className="min-h-4 text-xs font-medium text-rose-400 dark:text-red-400">{shownError}</p>

      <div className="flex justify-end gap-2">
        <button type="button" onClick={onClose}
                className="h-9 px-4 rounded-lg text-xs font-semibold bg-zinc-100 text-zinc-900 dark:bg-neutral-800 dark:text-stone-50">
          취소
        </button>
        <button type="submit" disabled={pending} aria-busy={pending || undefined}
                className="h-9 px-4 rounded-lg text-xs font-semibold bg-orange-600 text-stone-50 disabled:cursor-wait">
          승인
        </button>
      </div>
    </form>
  );
}
