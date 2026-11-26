import type { TaskStatus } from '@/types/api';

/** 할 일 상태의 화면 이름. 상태 알약과 상태 필터가 같이 쓴다 (순서 = 필터 목록 순서) */
export const TASK_STATUS_LABEL: Record<TaskStatus, string> = {
  OVERDUE: '기한 지남',
  DUE_SOON: '마감 임박',
  DUE_WEEK: '7일 안',
  PLANNED: '예정',
  AWAITING_REVIEW: '확인 대기',
  DONE: '완료',
  ALWAYS: '상시',
};
