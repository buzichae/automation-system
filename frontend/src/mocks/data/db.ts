import type { Area, Business, OrgUnit, RoleAssignment, User } from '@/types/api';

/** 개발용 가짜 데이터. 새로고침하면 처음 상태로 돌아간다 (로그인 세션만 sessionStorage에 유지). */
export const orgUnits: OrgUnit[] = [
  { id: 1, name: '조직 단위 1', order: 1, active: true, isPublic: false },
  { id: 2, name: '조직 단위 2', order: 2, active: true, isPublic: false },
  { id: 3, name: '조직 단위 3', order: 3, active: true, isPublic: false },
  { id: 4, name: '조직 단위 4', order: 4, active: false, isPublic: false },
];

export const businesses: Business[] = [
  { id: 1, name: '사업 1', order: 1, active: true },
  { id: 2, name: '사업 2', order: 2, active: true },
];

export const areas: Area[] = [
  { id: 1, code: 'area1', name: '영역 1', order: 1, canViewOtherAreas: true, delegationEnabled: true, active: true },
  { id: 2, code: 'area2', name: '영역 2', order: 2, canViewOtherAreas: true, delegationEnabled: false, active: true },
  { id: 3, code: 'area3', name: '영역 3', order: 3, canViewOtherAreas: false, delegationEnabled: true, active: true },
];

function user(
  id: number,
  email: string,
  name: string,
  status: User['status'],
  orgUnit: string | null,
  areaNames: string[],
  roles: RoleAssignment[],
): User {
  return { id, email, name, status, orgUnit, areas: areaNames, roles };
}

export const users: User[] = [
  user(1, 'admin01@example.com', '관리자 예시', 'ACTIVE', null, [], [{ role: 'ADMIN', scopeType: 'ALL', scopeValue: null }]),
  user(2, 'lead01@example.com', '리더 예시', 'ACTIVE', '조직 단위 1', [], [
    { role: 'LEADER', scopeType: 'ORG_UNIT', scopeValue: '조직 단위 1' },
  ]),
  user(3, 'user01@example.com', '담당자 예시', 'ACTIVE', '조직 단위 1', ['영역 1'], [
    { role: 'ASSIGNEE', scopeType: null, scopeValue: null },
  ]),
  user(4, 'old01@example.com', '비활성 예시', 'INACTIVE', '조직 단위 2', ['영역 2'], []),
  user(20, 'new01@example.com', '신규 예시 1', 'PENDING', null, [], []),
  user(21, 'new02@example.com', '신규 예시 2', 'PENDING', null, [], []),
];

let nextId = 100;
export function nextUserId() {
  return nextId++;
}

const SESSION_KEY = 'mock-session-email';

export function currentUser(): User | undefined {
  const email = sessionStorage.getItem(SESSION_KEY);
  return users.find((u) => u.email === email);
}

export function startSession(email: string) {
  sessionStorage.setItem(SESSION_KEY, email);
}

export function endSession() {
  sessionStorage.removeItem(SESSION_KEY);
}
