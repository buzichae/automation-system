import type { Role, UserStatus } from '@/types/api';

export const ROLE_LABEL: Record<Role, string> = {
  ASSIGNEE: '담당자',
  LEADER: '리더',
  ADMIN: '관리자',
  VIEWER: '보기 전용',
};

export const STATUS_LABEL: Record<UserStatus, string> = {
  PENDING: '승인 대기',
  ACTIVE: '활성',
  INACTIVE: '비활성',
};
