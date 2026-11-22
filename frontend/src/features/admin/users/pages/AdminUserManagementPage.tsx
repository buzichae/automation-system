import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { ApiError } from '@/lib/api/errors';
import type { User } from '@/types/api';
import { UserDecisionDialog, type UserDecision } from '../components/UserDecisionDialog';
import { useUpdateUser, useUsers } from '../hooks';
import { ROLE_LABEL } from '../labels';

/** 한 번에 받는 수(서버 상한). 시안에 페이지 이동이 없다 */
const PAGE_SIZE = 100;

const text = 'font-medium text-zinc-900 dark:text-greyscale-50';
const muted = 'font-medium text-neutral-700 dark:text-greyscale-300';
// 시안: 표 안 버튼은 줄 위에서 13px
const button = 'relative top-px rounded-lg px-3 py-1 text-lg font-bold leading-7 text-white whitespace-nowrap cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
const sectionTitle = 'text-lg font-bold leading-7 text-neutral-700 dark:text-greyscale-300';

function rolesText(u: User) {
  if (u.roles.length === 0) return '-';
  return u.roles.map((r) => (r.scopeValue ? `${ROLE_LABEL[r.role]}(${r.scopeValue})` : ROLE_LABEL[r.role])).join(', ');
}

/**
 * 사용자와 승인 (관리자, 시안 기준): 승인 대기 표 + 사용자 표(활성화·비활성화).
 * 승인·거절·사용자 등록은 역할·소속·사유를 받는 팝업(`UserDecisionDialog`)에서 한다. [사용자 등록]은 「사용자」 표 위 오른쪽(시안 11/22).
 */
export function AdminUserManagementPage() {
  const pendingUsers = useUsers({ status: 'PENDING', size: PAGE_SIZE });
  const allUsers = useUsers({ size: PAGE_SIZE });
  const updateUser = useUpdateUser();
  const [decision, setDecision] = useState<UserDecision | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const members = (allUsers.data?.items ?? []).filter((u) => u.status !== 'PENDING');

  function toggleActive(u: User) {
    setNotice(null);
    const next = u.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    updateUser.mutate(
      { id: u.id, patch: { status: next } },
      { onSuccess: () => setNotice(`${u.email} 계정을 ${next === 'ACTIVE' ? '활성화' : '비활성화'}했어요.`) },
    );
  }

  const pendingColumns: DataTableColumn<User>[] = [
    { key: 'email', header: '이메일', className: 'w-[48.4%] pl-[43px]', cell: (u) => <span className={`${text} break-all`}>{u.email}</span> },
    { key: 'name', header: '이름', className: 'w-[27%] pl-0', cell: (u) => <span className={text}>{u.name || '-'}</span> },
    {
      key: 'approve',
      header: <span className="sr-only">승인</span>,
      className: 'w-[10.5%] pl-0',
      cell: (u) => (
        <button type="button" onClick={() => setDecision({ kind: 'approve', user: u })} className={`${button} bg-orange-600`}>
          승인
        </button>
      ),
    },
    {
      key: 'reject',
      header: <span className="sr-only">거절</span>,
      className: 'pl-0',
      cell: (u) => (
        <button type="button" onClick={() => setDecision({ kind: 'reject', user: u })} className={`${button} bg-zinc-600`}>
          거절
        </button>
      ),
    },
  ];

  const memberColumns: DataTableColumn<User>[] = [
    { key: 'email', header: '이메일', className: 'w-[22%] pl-[43px]', cell: (u) => <span className={`${text} break-all`}>{u.email}</span> },
    { key: 'name', header: '이름', className: 'w-[10.6%] pl-0', cell: (u) => <span className={text}>{u.name}</span> },
    { key: 'status', header: '상태', className: 'w-[11.2%] pl-0', cell: (u) => <span className={muted}>{u.status === 'ACTIVE' ? '활성' : '비활성'}</span> },
    { key: 'org', header: '소속', className: 'w-[13.9%] pl-0', cell: (u) => <span className={muted}>{u.orgUnit ?? '-'}</span> },
    { key: 'areas', header: '영역', className: 'w-[12%] pl-0', cell: (u) => <span className={muted}>{u.areas.length ? u.areas.join(', ') : '-'}</span> },
    { key: 'roles', header: '역할', className: 'w-[20%] pl-0', cell: (u) => <span className={muted}>{rolesText(u)}</span> },
    {
      key: 'toggle',
      header: <span className="sr-only">활성 상태 바꾸기</span>,
      className: 'pl-0',
      cell: (u) => (
        <button type="button" disabled={updateUser.isPending} onClick={() => toggleActive(u)} className={`${button} bg-zinc-600`}>
          {u.status === 'ACTIVE' ? '비활성화' : '활성화'}
        </button>
      ),
    },
  ];

  return (
    <div className="flex flex-col">
      <div className="flex flex-col">
          <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">사용자와 승인</h1>
          <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">
            승인 대기 계정에 소속과 역할을 정해 주세요. 사람은 이메일로 구분해요(동명이인 있음).
          </p>
      </div>

      {notice && (
        <p role="status" className="mt-4 text-base font-medium text-zinc-600 dark:text-greyscale-400">
          {notice}
        </p>
      )}
      {updateUser.isError && (
        <p role="alert" className="mt-4 text-base font-medium text-red-800 dark:text-red-300">
          {updateUser.error instanceof ApiError ? updateUser.error.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.'}
        </p>
      )}

      <section aria-labelledby="pending-title" className="mt-10 flex flex-col">
        <h2 id="pending-title" className={sectionTitle}>
          승인 대기
        </h2>
        {pendingUsers.isPending ? (
          <LoadingState label="승인 대기 계정을 불러오는 중" rows={2} />
        ) : pendingUsers.isError ? (
          <ErrorState title="승인 대기 목록을 불러오지 못했어요." onRetry={() => void pendingUsers.refetch()} />
        ) : pendingUsers.data.items.length === 0 ? (
          <EmptyState title="승인 대기 중인 계정이 없어요." className="py-8" />
        ) : (
          <DataTable className="table-fixed" caption="승인 대기 계정" columns={pendingColumns} rows={pendingUsers.data.items} getRowKey={(u) => u.id} />
        )}
      </section>

      <section aria-labelledby="members-title" className="mt-[72px] flex flex-col">
        {/* 시안(11/22): 「사용자」 제목 줄 오른쪽에 [사용자 등록], 버튼 아래끝은 표에서 9px 위 */}
        <div className="flex items-end justify-between gap-4">
          <h2 id="members-title" className={sectionTitle}>
            사용자
          </h2>
          <button
            type="button"
            onClick={() => {
              setNotice(null);
              setDecision({ kind: 'create', user: null });
            }}
            className="mb-[9px] shrink-0 rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white whitespace-nowrap cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
          >
            사용자 등록
          </button>
        </div>
        {allUsers.isPending ? (
          <LoadingState label="사용자를 불러오는 중" />
        ) : allUsers.isError ? (
          <ErrorState title="사용자 목록을 불러오지 못했어요." onRetry={() => void allUsers.refetch()} />
        ) : members.length === 0 ? (
          <EmptyState title="사용자가 없어요." className="py-8" />
        ) : (
          <DataTable className="table-fixed" caption="사용자" columns={memberColumns} rows={members} getRowKey={(u) => u.id} />
        )}
      </section>

      <UserDecisionDialog
        decision={decision}
        onClose={() => setDecision(null)}
        onDone={(message) => {
          setDecision(null);
          setNotice(message);
        }}
      />
    </div>
  );
}
