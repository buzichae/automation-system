import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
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

/** 이름 길이 상한 (서버 검증과 같음) */
export const USER_NAME_MAX = 50;

/** 거절 사유 길이 상한 (서버 검증과 같음) */
export const REJECT_REASON_MAX = 500;

export type ApproveInput = {
  /** 승인하면서 입력하는 이름(필수, 50자 이하). Google 로그인은 이메일만 저장하므로 승인할 때 넣는다(운영 측 11/16 답변) */
  name: string;
  roles: RoleAssignment[];
  orgUnit: string;
  /** 소속 영역 이름. 서버가 한 사람당 하나까지만 허용 */
  areas?: string[];
};

/** 사용자 미리 등록(관리자): 승인과 같은 값에 이메일을 더한다. 등록하면 바로 활성(운영 측 11/16 답변 4번) */
export type CreateUserInput = ApproveInput & {
  /** 로그인할 이메일. 서버가 앞뒤 공백을 떼고 소문자로 저장한다 */
  email: string;
};

/** 사용자 수정: 바뀐 필드만 보낸다. 상태는 활성/비활성만 바꿀 수 있다(승인 대기는 승인·거절로) */
export type UserPatch = {
  name?: string;
  /** 조직 단위 이름 */
  orgUnit?: string;
  /** 소속 영역 이름들 */
  areas?: string[];
  status?: 'ACTIVE' | 'INACTIVE';
};

export function getUsers(query: UsersQuery = {}) {
  return api<Paged<User>>(`/admin/users${toQueryString(query)}`);
}

/**
 * 사용자 미리 등록(관리자 전용, 바로 활성). 같은 이메일의 빈 과정 담당 자리는 승인처럼 이 사람에게 연결된다.
 * 이미 있는 이메일은 409 `EMAIL_DUPLICATE`(승인 대기면 `USER_PENDING`), 허용 도메인이 아니면 403 `DOMAIN_NOT_ALLOWED`
 */
export function createUser(input: CreateUserInput) {
  return api<{ user: User; linkedCourseCount: number }>('/admin/users', { method: 'POST', body: JSON.stringify(input) });
}

export function approveUser(id: number, input: ApproveInput) {
  return api<{ user: User; linkedCourseCount: number }>(`/admin/users/${id}/approve`, {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

/** 가입 거절. 사유는 필수(비거나 공백뿐이면 400 `VALIDATION_FAILED`, 500자 이하)이고 감사 로그에만 남는다 */
export function rejectUser(id: number, reason: string) {
  return api<{ user: User }>(`/admin/users/${id}/reject`, {
    method: 'POST',
    body: JSON.stringify({ reason }),
  });
}

/** 역할 줄을 통째로 교체한다 */
export function replaceUserRoles(id: number, roles: RoleAssignment[]) {
  return api<{ user: User }>(`/admin/users/${id}/roles`, {
    method: 'PUT',
    body: JSON.stringify({ roles }),
  });
}

/** 이름·소속·상태를 수정한다(관리자). 마지막 관리자는 비활성화할 수 없다(422 LAST_ADMIN) */
export function updateUser(id: number, patch: UserPatch) {
  return api<{ user: User }>(`/admin/users/${id}`, { method: 'PATCH', body: JSON.stringify(patch) });
}
