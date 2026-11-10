import { api } from '@/lib/api/client';
import type { Paged, RoleAssignment, User, UserStatus } from '@/types/api';

export type UsersQuery = {
  /** 리더는 PENDING만 조회 가능 */
  status?: UserStatus;
  /** 이름·이메일 검색 */
  q?: string;
  page?: number;
  /** 1~100 (서버 상한) */
  size?: number;
};

export type ApproveInput = {
  roles: RoleAssignment[];
  orgUnit: string;
  /** 소속 영역 이름. 서버가 한 사람당 하나까지만 허용 */
  areas?: string[];
};

function toSearch(query: UsersQuery) {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== '') params.set(key, String(value));
  }
  const text = params.toString();
  return text ? `?${text}` : '';
}

export function getUsers(query: UsersQuery = {}) {
  return api<Paged<User>>(`/admin/users${toSearch(query)}`);
}

export function approveUser(id: number, input: ApproveInput) {
  return api<{ user: User; linkedCourseCount: number }>(`/admin/users/${id}/approve`, {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

export function rejectUser(id: number, reason?: string) {
  return api<{ user: User }>(`/admin/users/${id}/reject`, {
    method: 'POST',
    body: JSON.stringify(reason ? { reason } : {}),
  });
}

/** 역할 줄을 통째로 교체한다 */
export function replaceUserRoles(id: number, roles: RoleAssignment[]) {
  return api<{ user: User }>(`/admin/users/${id}/roles`, {
    method: 'PUT',
    body: JSON.stringify({ roles }),
  });
}
