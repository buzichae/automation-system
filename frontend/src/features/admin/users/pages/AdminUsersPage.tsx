import { useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router';
import { useMe } from '@/features/auth';
import { useAreas, useOrgUnits } from '@/features/admin/master';
import { ApiError } from '@/lib/api/errors';
import type { Role, User, UserStatus } from '@/types/api';
import { useApproveUser, useRejectUser, useUsers } from '../hooks';
import { ROLE_LABEL, STATUS_LABEL } from '../labels';
import { ApproveDialog } from '../components/ApproveDialog';
import { RejectDialog } from '../components/RejectDialog';

const PAGE_SIZE = 20;
const STATUS_TABS: (UserStatus | 'ALL')[] = ['PENDING', 'ACTIVE', 'INACTIVE', 'ALL'];

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '요청에 실패했어요. 잠시 후 다시 시도해 주세요.';
}

function rolesText(user: User) {
  if (user.roles.length === 0) return '-';
  return user.roles
    .map((r) => (r.scopeValue ? `${ROLE_LABEL[r.role]}(${r.scopeValue})` : ROLE_LABEL[r.role]))
    .join(', ');
}

/**
 * 가입 승인 화면 (임시: 프로토타입 동작 기준, 시안 전).
 * 관리자는 전체 사용자를, 리더는 승인 대기만 본다. 권한 판정은 서버가 하며, 화면은 역할로 보이는 것만 가른다.
 */
export function AdminUsersPage() {
  const me = useMe();
  const [searchParams, setSearchParams] = useSearchParams();

  const myRoles = me.data?.user.roles ?? [];
  const isAdmin = myRoles.some((r) => r.role === 'ADMIN');
  const isLeader = myRoles.some((r) => r.role === 'LEADER');

  // 필터·검색·쪽은 주소에 둔다. 리더는 승인 대기만 볼 수 있다.
  const tab = (isAdmin ? (searchParams.get('status') as UserStatus | 'ALL' | null) : null) ?? 'PENDING';
  const q = searchParams.get('q') ?? '';
  const page = Math.max(1, Number(searchParams.get('page')) || 1);

  const users = useUsers({ status: tab === 'ALL' ? undefined : tab, q, page, size: PAGE_SIZE });
  const orgUnits = useOrgUnits();
  const areas = useAreas();
  const approve = useApproveUser();
  const reject = useRejectUser();

  const [approving, setApproving] = useState<User | null>(null);
  const [rejecting, setRejecting] = useState<User | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  if (me.isPending) return <p role="status" className="text-sm text-stone-500">불러오는 중…</p>;
  if (!isAdmin && !isLeader) {
    return <p role="alert" className="py-10 text-center text-sm text-stone-500 dark:text-stone-400">이 화면을 볼 수 있는 역할이 아니에요.</p>;
  }

  // 리더는 자기 조직 단위 소속으로만 승인할 수 있다 (서버가 최종 판정)
  const leaderOrgNames = myRoles.filter((r) => r.role === 'LEADER' && r.scopeType === 'ORG_UNIT').map((r) => r.scopeValue);
  const selectableOrgUnits = (orgUnits.data?.items ?? []).filter(
    (o) => o.active && (isAdmin || leaderOrgNames.includes(o.name)),
  );
  const grantableRoles: Role[] = isAdmin ? ['ASSIGNEE', 'LEADER', 'ADMIN'] : ['ASSIGNEE', 'LEADER'];

  function updateParams(next: Record<string, string | null>) {
    const params = new URLSearchParams(searchParams);
    for (const [key, value] of Object.entries(next)) {
      if (value) params.set(key, value);
      else params.delete(key);
    }
    setSearchParams(params, { replace: true });
  }

  function handleSearch(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const value = String(new FormData(e.currentTarget).get('q') ?? '').trim();
    updateParams({ q: value || null, page: null });
  }

  const total = users.data?.total ?? 0;
  const lastPage = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <section className="flex flex-col gap-4">
      <div>
        <h1 className="text-xl font-bold">{isAdmin ? '사용자와 승인' : '가입 승인'}</h1>
        <p className="text-sm text-stone-500 dark:text-stone-400">
          {isAdmin
            ? '승인 대기 계정에 소속과 역할을 정해 주세요. 사람은 이메일로 구분해요.'
            : '리더는 승인 대기만 볼 수 있고, 소속은 자기 조직 단위로만 지정해요.'}
        </p>
      </div>

      {notice && <p role="status" className="rounded-lg bg-green-50 px-3 py-2 text-sm text-green-800">{notice}</p>}

      <div className="flex flex-wrap items-center gap-2">
        {isAdmin && (
          <div role="group" aria-label="상태 필터" className="flex gap-1">
            {STATUS_TABS.map((s) => (
              <button key={s} type="button" aria-pressed={tab === s}
                      onClick={() => updateParams({ status: s === 'PENDING' ? null : s, page: null })}
                      className="h-8 px-3 rounded-lg text-xs font-semibold bg-white dark:bg-zinc-900 aria-pressed:bg-orange-600 aria-pressed:text-stone-50 cursor-pointer">
                {s === 'ALL' ? '전체' : STATUS_LABEL[s]}
              </button>
            ))}
          </div>
        )}
        <form onSubmit={handleSearch} role="search" className="ml-auto flex gap-1">
          <label htmlFor="user-q" className="sr-only">이름·이메일 검색</label>
          <input id="user-q" name="q" defaultValue={q} placeholder="이름·이메일"
                 className="h-8 rounded-lg border border-stone-300 bg-white px-2 text-sm text-zinc-900" />
          <button type="submit" className="h-8 px-3 rounded-lg text-xs font-semibold bg-zinc-200 dark:bg-neutral-800 cursor-pointer">검색</button>
        </form>
      </div>

      {users.isPending && <p role="status" className="text-sm text-stone-500">불러오는 중…</p>}
      {users.isError && (
        <p role="alert" className="text-sm text-rose-400 dark:text-red-400">
          {errorText(users.error)}{' '}
          <button type="button" onClick={() => void users.refetch()} className="underline cursor-pointer">다시 시도</button>
        </p>
      )}
      {users.data && users.data.items.length === 0 && (
        <p className="py-10 text-center text-sm text-stone-500 dark:text-stone-400">
          {tab === 'PENDING' ? '승인 대기 중인 계정이 없어요.' : '조건에 맞는 사용자가 없어요.'}
        </p>
      )}

      {users.data && users.data.items.length > 0 && (
        <div className="overflow-x-auto rounded-lg bg-white dark:bg-zinc-900">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">사용자 목록</caption>
            <thead className="text-xs text-stone-500 dark:text-stone-400">
              <tr>
                <th scope="col" className="p-3">이메일</th>
                <th scope="col" className="p-3">이름</th>
                <th scope="col" className="p-3">상태</th>
                <th scope="col" className="p-3">소속</th>
                <th scope="col" className="p-3">역할</th>
                <th scope="col" className="p-3"><span className="sr-only">처리</span></th>
              </tr>
            </thead>
            <tbody>
              {users.data.items.map((u) => (
                <tr key={u.id} className="border-t border-stone-200 dark:border-stone-700">
                  <td className="p-3">{u.email}</td>
                  <td className="p-3">{u.name}</td>
                  <td className="p-3">{STATUS_LABEL[u.status]}</td>
                  <td className="p-3">{[u.orgUnit, ...u.areas].filter(Boolean).join(' · ') || '-'}</td>
                  <td className="p-3">{rolesText(u)}</td>
                  <td className="p-3 whitespace-nowrap">
                    {u.status === 'PENDING' && (
                      <span className="flex gap-1">
                        <button type="button" onClick={() => { approve.reset(); setApproving(u); }}
                                className="h-8 px-3 rounded-lg text-xs font-semibold bg-orange-600 text-stone-50 cursor-pointer">
                          승인
                        </button>
                        <button type="button" onClick={() => { reject.reset(); setRejecting(u); }}
                                className="h-8 px-3 rounded-lg text-xs font-semibold bg-zinc-100 text-zinc-900 dark:bg-neutral-800 dark:text-stone-50 cursor-pointer">
                          거절
                        </button>
                      </span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {total > PAGE_SIZE && (
        <nav aria-label="쪽 이동" className="flex items-center justify-center gap-3 text-sm">
          <button type="button" disabled={page <= 1} onClick={() => updateParams({ page: String(page - 1) })}
                  className="h-8 px-3 rounded-lg bg-white dark:bg-zinc-900 disabled:opacity-50 cursor-pointer">이전</button>
          <span aria-current="page">{page} / {lastPage}</span>
          <button type="button" disabled={page >= lastPage} onClick={() => updateParams({ page: String(page + 1) })}
                  className="h-8 px-3 rounded-lg bg-white dark:bg-zinc-900 disabled:opacity-50 cursor-pointer">다음</button>
        </nav>
      )}

      <ApproveDialog
        user={approving}
        orgUnits={selectableOrgUnits}
        areas={(areas.data?.items ?? []).filter((a) => a.active)}
        grantableRoles={grantableRoles}
        pending={approve.isPending}
        error={approve.isError ? errorText(approve.error) : null}
        onClose={() => setApproving(null)}
        onSubmit={(input) =>
          approving &&
          approve.mutate({ id: approving.id, ...input }, {
            onSuccess: (res) => {
              setApproving(null);
              setNotice(`${res.user.email} 계정을 승인했어요. 같은 이메일로 연결된 과정 담당 자리: ${res.linkedCourseCount}개`);
            },
          })
        }
      />
      <RejectDialog
        user={rejecting}
        pending={reject.isPending}
        error={reject.isError ? errorText(reject.error) : null}
        onClose={() => setRejecting(null)}
        onSubmit={(reason) =>
          rejecting &&
          reject.mutate({ id: rejecting.id, reason: reason || undefined }, {
            onSuccess: (res) => {
              setRejecting(null);
              setNotice(`${res.user.email} 계정을 거절했어요. 사유는 감사 로그에 남아요.`);
            },
          })
        }
      />
    </section>
  );
}
