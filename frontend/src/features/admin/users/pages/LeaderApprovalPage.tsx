import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { useAreas, useOrgUnits } from '@/features/admin/master';
import { useMe } from '@/features/auth';
import { tableActionButton } from '@/features/tasks';
import { ApiError } from '@/lib/api/errors';
import type { Role, RoleAssignment, User } from '@/types/api';
import { REJECT_REASON_MAX, USER_NAME_MAX, type ApproveInput } from '../api';
import { useApproveUser, useRejectUser, useUsers } from '../hooks';
import { ROLE_LABEL } from '../labels';

/** 승인 대기는 한 번에 받는다. 시안에 페이지 이동이 없다 */
const PAGE_SIZE = 100;

/** 범위 유형: 조직 단위 또는 영역 (API의 scopeType 이름과 맞춘다) */
type ScopeKind = 'ORG_UNIT' | 'AREA';
const SCOPE_LABEL: Record<ScopeKind, string> = { ORG_UNIT: '조직 단위', AREA: '영역' };

type Draft = { name: string; role: Role; scope: ScopeKind; value: string; reason: string };

// 시안: 입력 칸은 줄 위에서 13px (버튼은 12px) → 1px 내린다
const control =
  'relative top-px h-9 rounded-sm bg-stone-200 dark:bg-zinc-700 px-2 text-lg font-medium leading-7 text-zinc-900 dark:text-stone-50 focus-visible:outline-2 focus-visible:outline-orange-600';
const rejectButton =
  'rounded-lg bg-slate-50 dark:bg-zinc-800 px-3 py-1 text-lg font-bold leading-7 text-zinc-900 dark:text-stone-50 outline outline-1 -outline-offset-1 outline-neutral-500 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600';

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
}

/**
 * 가입 승인 (시안 화면 + API 규칙). 승인 대기 계정을 줄마다 바로 승인·거절한다.
 * - 조직 단위 리더: 담당자·리더 역할까지 줄 수 있고, 소속은 자기 조직 단위(또는 그 안의 영역)로만 정한다(질의응답 12번).
 * - 영역 리더: 승인할 수 없다(API 임시안, 403). 목록만 보인다.
 * 관리자는 「사용자와 승인」 화면(`AdminUserManagementPage`)을 쓴다.
 * 최종 권한 판정은 서버가 한다.
 */
export function LeaderApprovalPage() {
  const me = useMe();
  const users = useUsers({ status: 'PENDING', size: PAGE_SIZE });
  const orgUnits = useOrgUnits();
  const areas = useAreas();
  const approve = useApproveUser();
  const reject = useRejectUser();
  const [drafts, setDrafts] = useState<Record<number, Draft>>({});
  const [notice, setNotice] = useState<string | null>(null);

  const myRoles = me.data?.user.roles ?? [];
  const isLeader = myRoles.some((r) => r.role === 'LEADER');

  // 리더가 정할 수 있는 조직 단위: 리더 범위의 조직 단위. 없으면 영역 리더라 승인할 수 없다
  const leaderOrgNames = myRoles.filter((r) => r.role === 'LEADER' && r.scopeType === 'ORG_UNIT').map((r) => r.scopeValue);
  const canApprove = leaderOrgNames.length > 0;
  const orgOptions = (orgUnits.data?.items ?? [])
    .filter((o) => o.active && leaderOrgNames.includes(o.name))
    .map((o) => o.name);
  const areaOptions = (areas.data?.items ?? []).filter((a) => a.active).map((a) => a.name);
  const scopeKinds: ScopeKind[] = ['ORG_UNIT', 'AREA'];
  const grantableRoles: Role[] = ['ASSIGNEE', 'LEADER'];

  /**
   * 줄의 입력값. 이름은 가입 때 받은 이름(서버가 이메일 앞부분으로 채워 둔 값)을 기본으로 둔다.
   * 범위값이 목록에 없으면(목록을 늦게 받았을 때 등) 첫 항목으로 맞춘다
   */
  function draftOf(user: User): Draft {
    const base = drafts[user.id] ?? { name: user.name ?? '', role: 'ASSIGNEE', scope: 'ORG_UNIT', value: '', reason: '' };
    const options = base.scope === 'ORG_UNIT' ? orgOptions : areaOptions;
    return { ...base, value: options.includes(base.value) ? base.value : (options[0] ?? '') };
  }

  function update(user: User, patch: Partial<Draft>) {
    setDrafts((prev) => ({ ...prev, [user.id]: { ...draftOf(user), ...patch } }));
  }

  function toInput(d: Draft): ApproveInput {
    // 영역으로 정하면 조직 단위는 리더 자신의 조직 단위가 된다
    const orgUnit = d.scope === 'ORG_UNIT' ? d.value : (orgOptions[0] ?? '');
    const roles: RoleAssignment[] =
      d.role === 'LEADER'
        ? [{ role: 'LEADER', scopeType: d.scope, scopeValue: d.value }]
        : [{ role: 'ASSIGNEE', scopeType: null, scopeValue: null }];
    return { name: d.name.trim(), roles, orgUnit, areas: d.scope === 'AREA' ? [d.value] : [] };
  }

  function handleApprove(user: User) {
    setNotice(null);
    approve.mutate(
      { id: user.id, ...toInput(draftOf(user)) },
      { onSuccess: (res) => setNotice(`${res.user.email} 계정을 승인했어요. 연결된 과정 담당 자리: ${res.linkedCourseCount}개`) },
    );
  }

  function handleReject(user: User) {
    setNotice(null);
    reject.mutate(
      { id: user.id, reason: draftOf(user).reason.trim() },
      { onSuccess: (res) => setNotice(`${res.user.email} 계정을 거절했어요.`) },
    );
  }

  const pending = approve.isPending || reject.isPending;

  // 열 너비: 시안(이름 열이 없던 때)의 거절 사유 960 · 거절 1159 · 승인 1305px 위치는 그대로 두고,
  // 이름 열(승인 때 이름 필수, 11/16 답변)은 앞쪽 열들을 줄여서 넣었다
  const columns: DataTableColumn<User>[] = [
    {
      key: 'email',
      header: '이메일',
      className: 'w-[16%] pl-[43px] pr-2',
      cell: (u) => <span className="break-all font-medium text-zinc-900 dark:text-stone-50">{u.email}</span>,
    },
    {
      key: 'name',
      header: '이름',
      className: 'w-[11.5%] pl-0 pr-3',
      cell: (u) => (
        <input
          aria-label={`${u.email} 이름`}
          value={draftOf(u).name}
          onChange={(e) => update(u, { name: e.target.value })}
          maxLength={USER_NAME_MAX}
          placeholder="이름 (필수)"
          className={`${control} w-full placeholder:text-neutral-500`}
        />
      ),
    },
    {
      key: 'role',
      header: '역할',
      className: 'w-[10%] pl-0',
      cell: (u) => (
          <select
            aria-label={`${u.email} 역할`}
            value={draftOf(u).role}
            onChange={(e) => update(u, { role: e.target.value as Role })}
            className={`${control} pr-0.5 cursor-pointer`}
          >
            {grantableRoles.map((r) => (
              <option key={r} value={r}>
                {ROLE_LABEL[r]}
              </option>
            ))}
          </select>
      ),
    },
    {
      key: 'scope',
      header: '범위 유형',
      className: 'w-[13.5%] pl-0',
      cell: (u) => {
        const d = draftOf(u);
        return (
          <select
            aria-label={`${u.email} 범위 유형`}
            value={d.scope}
            onChange={(e) => {
              const scope = e.target.value as ScopeKind;
              update(u, { scope, value: (scope === 'ORG_UNIT' ? orgOptions : areaOptions)[0] ?? '' });
            }}
            className={`${control} pr-0.5 cursor-pointer`}
          >
            {scopeKinds.map((s) => (
              <option key={s} value={s}>
                {SCOPE_LABEL[s]}
              </option>
            ))}
          </select>
        );
      },
    },
    {
      key: 'value',
      header: '범위값',
      className: 'w-[14.7%] pl-0',
      cell: (u) => {
        const d = draftOf(u);
        const options = d.scope === 'ORG_UNIT' ? orgOptions : areaOptions;
        return (
          <select
            aria-label={`${u.email} 범위값`}
            value={d.value}
            onChange={(e) => update(u, { value: e.target.value })}
            className={`${control} max-w-full pr-0.5 cursor-pointer`}
          >
            {options.map((o) => (
              <option key={o} value={o}>
                {o}
              </option>
            ))}
          </select>
        );
      },
    },
    {
      key: 'reason',
      header: <span className="sr-only">거절 사유</span>,
      className: 'w-[13.6%] pl-0',
      cell: (u) => (
        <input
          aria-label={`${u.email} 거절 사유`}
          value={draftOf(u).reason}
          maxLength={REJECT_REASON_MAX}
          onChange={(e) => update(u, { reason: e.target.value })}
          placeholder="거절 사유 (필수)"
          className={`${control} w-44 max-w-full placeholder:text-neutral-500`}
        />
      ),
    },
    {
      key: 'reject',
      header: <span className="sr-only">거절</span>,
      className: 'w-[10%] pl-0',
      cell: (u) => (
        <button type="button" disabled={!canApprove || pending || draftOf(u).reason.trim() === ''} onClick={() => handleReject(u)} className={rejectButton}>
          거절
        </button>
      ),
    },
    {
      key: 'approve',
      header: <span className="sr-only">승인</span>,
      className: 'pl-0',
      cell: (u) => (
        <button type="button" disabled={!canApprove || pending || draftOf(u).value === '' || draftOf(u).name.trim() === ''} onClick={() => handleApprove(u)} className={tableActionButton}>
          승인
        </button>
      ),
    },
  ];

  if (me.isPending) return <LoadingState label="불러오는 중" rows={3} />;
  if (!isLeader) return <EmptyState title="이 화면을 볼 수 있는 역할이 아니에요." />;

  const actionError = approve.error ?? reject.error;

  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-stone-50">가입 승인</h1>
      {/* 시안: 설명 줄은 위에서 86px (제목과 2px 겹침) */}
      <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-stone-300">
        {canApprove
            ? '담당자·리더 역할까지, 자기 조직 단위 소속으로만 승인할 수 있습니다.'
            : '영역 리더는 가입을 승인할 수 없습니다. 관리자나 조직 단위 리더에게 요청해 주세요.'}
      </p>

      {notice && (
        <p role="status" className="mt-4 text-base font-medium text-zinc-600 dark:text-stone-400">
          {notice}
        </p>
      )}
      {actionError && (
        <p role="alert" className="mt-4 text-base font-medium text-red-800 dark:text-red-300">
          {errorText(actionError)}
        </p>
      )}

      <div className="mt-[41px]">
        {users.isPending ? (
          <LoadingState label="승인 대기 계정을 불러오는 중" />
        ) : users.isError ? (
          <ErrorState title="승인 대기 목록을 불러오지 못했어요." onRetry={() => void users.refetch()} />
        ) : users.data.items.length === 0 ? (
          <EmptyState title="승인 대기 중인 계정이 없어요." />
        ) : (
          <DataTable
            className="table-fixed"
            headerClassName="bg-zinc-100"
            caption="승인 대기 계정"
            columns={columns}
            rows={users.data.items}
            getRowKey={(u) => u.id}
          />
        )}
      </div>
    </div>
  );
}
