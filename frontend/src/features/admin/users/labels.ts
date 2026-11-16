import type { Role } from '@/types/api';

export const ROLE_LABEL: Record<Role, string> = {
  ASSIGNEE: '담당자',
  LEADER: '리더',
  ADMIN: '관리자',
  VIEWER: '보기 전용',
};
