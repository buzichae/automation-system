import type { Course, Task } from '@/types/api';

const assignee = { email: 'user01@example.com', name: '담당자 예시' };
/** 공통 업무 지정 후보로만 쓰는 다른 과정 담당자 (로그인 계정은 없음) */
const otherAssignee = { email: 'user02@example.com', name: '담당자 예시 2' };

/** 개발용 가짜 할 일. 새로고침하면 처음 상태로 돌아간다 */
function task(id: number, name: string, status: Task['status'], dueDate: string | null, extra: Partial<Task> = {}): Task {
  return {
    id,
    courseId: 1,
    courseKey: 'C-0001',
    courseName: '과정 1',
    templateKey: `T-${id}`,
    name,
    stage: dueDate ? '단계 1' : '상시',
    area: '영역 1',
    tags: [],
    cycleNo: 0,
    baseDate: dueDate,
    offsetDays: 0,
    rawDate: dueDate,
    dueDate,
    shiftReason: null,
    status,
    reviewRequired: false,
    isDone: false,
    isConfirmed: false,
    needsAttention: false,
    assignees: [],
    owner: null,
    canConfirm: false,
    canResolveAttention: false,
    ...extra,
  };
}

export const tasks: Task[] = [
  task(1, '할 일 1', 'OVERDUE', '2026-11-03'),
  task(2, '할 일 2', 'OVERDUE', '2026-11-05', { rawDate: '2026-11-07', shiftReason: '토요일' }),
  task(3, '할 일 3', 'DUE_SOON', '2026-11-13'),
  task(4, '할 일 4', 'DUE_SOON', '2026-11-14'),
  task(5, '할 일 5', 'DUE_SOON', '2026-11-16'),
  task(6, '할 일 6', 'AWAITING_REVIEW', '2026-11-10', { isDone: true, reviewRequired: true, canConfirm: true, needsAttention: true, canResolveAttention: true, assignees: [assignee] }),
  task(7, '할 일 7', 'AWAITING_REVIEW', '2026-11-11', { isDone: true, reviewRequired: true, canConfirm: true, assignees: [assignee], rawDate: '2026-11-12', shiftReason: '공휴일' }),
  task(8, '할 일 8', 'PLANNED', '2026-12-01', { courseId: 2, courseKey: 'C-0002', courseName: '과정 2' }),
  task(9, '상시 업무 1', 'ALWAYS', null),
  task(10, '상시 업무 2', 'ALWAYS', null),
  // 같은 조직의 다른 영역: 리더가 보기만 한다(canConfirm false)
  task(11, '할 일 11', 'AWAITING_REVIEW', '2026-11-12', { isDone: true, reviewRequired: true, area: '영역 2', assignees: [{ email: 'old01@example.com', name: '비활성 예시' }] }),
  // 공통 업무(영역 없음): 맡은 사람이 없으면 과정 담당자 모두의 일
  task(12, '공통 업무 1', 'DUE_SOON', '2026-11-19', { area: null, assignees: [assignee, otherAssignee] }),
  // 다른 담당자가 맡은 공통 업무: user01에게는 「내 할 일」에서 빠지고 보기만 한다
  task(13, '공통 업무 2', 'PLANNED', '2026-11-27', { area: null, assignees: [assignee, otherAssignee], owner: otherAssignee }),
  // 맡은 사람이 완료해 리더 확인을 기다리는 공통 업무
  task(14, '공통 업무 3', 'AWAITING_REVIEW', '2026-11-09', { area: null, isDone: true, reviewRequired: true, canConfirm: true, assignees: [assignee, otherAssignee], owner: assignee }),
];

function course(id: number, name: string): Course {
  return {
    id,
    externalKey: `C-000${id}`,
    business: '사업 1',
    name,
    startDate: '2026-09-01',
    endDate: '2027-02-28',
    capacity: 30,
    lengthType: 'LONG',
    orgUnit: '조직 단위 1',
    status: 'ONGOING',
    progress: 50,
    assignees: {},
    warnings: [],
  };
}

export const courses: Course[] = [course(1, '과정 1'), course(2, '과정 2')];
