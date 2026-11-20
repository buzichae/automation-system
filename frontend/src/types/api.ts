export type UserStatus = "ACTIVE" | "PENDING" | "INACTIVE";
export type Role = "ASSIGNEE" | "LEADER" | "ADMIN";
export type ScopeType = "ALL" | "ORG_UNIT" | "AREA";

export type User = {
  id: number;
  email: string;
  name: string;
  status: UserStatus;
  orgUnit: string | null;
  areas: string[];
  roles: {
    role: Role;
    scopeType: ScopeType | null;
    scopeValue: string | null;
  }[];
};

/** 역할 한 줄. 담당자는 scopeType·scopeValue가 null */
export type RoleAssignment = User["roles"][number];

/** 목록 응답 공통 형태 (page는 1부터) */
export type Paged<T> = { items: T[]; page: number; size: number; total: number };

export type OrgUnit = { id: number; name: string; order: number; active: boolean; isPublic: boolean };

export type Area = {
  id: number;
  code: string;
  name: string;
  order: number;
  canViewOtherAreas: boolean;
  delegationEnabled: boolean;
  active: boolean;
};

/** 할 일 상태. AWAITING_REVIEW를 상태로 둘지는 질의응답 21번 기준 확인 필요 */
export type TaskStatus = "OVERDUE" | "DUE_SOON" | "DUE_WEEK" | "PLANNED" | "AWAITING_REVIEW" | "DONE" | "ALWAYS";

/** 할 일의 담당자·처리자. 시스템에 없는 이메일이면 name이 null */
export type Person = { email: string; name: string | null };

/** 할 일 (목록 한 줄). 상시 업무는 dueDate·rawDate가 null */
export type Task = {
  id: number;
  courseId: number;
  courseKey: string;
  courseName: string;
  templateKey: string;
  name: string;
  /** 업무 단계 이름 (서버가 주는 문자열 그대로. 상시 업무는 "상시") */
  stage: string;
  /** 영역 이름. 영역이 없는 공통 업무는 null */
  area: string | null;
  tags: string[];
  /** 월 주기 회차(1~), 그 외 0 */
  cycleNo: number;
  /** 기준일. 서버가 null을 줄 수 있다 */
  baseDate: string | null;
  offsetDays: number | null;
  /** 계산일(원래 날짜) */
  rawDate: string | null;
  /** 마감일(영업일). 상시는 null */
  dueDate: string | null;
  /** 당긴 사유 (토요일·일요일·공휴일 이름). 안 당겼으면 null */
  shiftReason: string | null;
  status: TaskStatus;
  reviewRequired: boolean;
  /** 담당자가 완료한 시점에 true. 리더 확인과 무관 */
  isDone: boolean;
  isConfirmed: boolean;
  /** 일정·템플릿이 바뀌어 완료 건이 어긋난 경우 */
  needsAttention: boolean;
  /** 담당자가 없는 영역이면 []. 공통 업무는 과정 담당자 모두(= 맡을 수 있는 사람) */
  assignees: Person[];
  /**
   * 공통 업무를 맡은 사람(운영 측 11/16 답변). 없으면 null — 과정 담당자 모두의 일.
   * 있으면 그 사람만 완료·메모하고, 다른 담당자는 보기만 한다.
   */
  owner: Person | null;
  /**
   * 지금 리더 확인을 할 수 있는지(상세 `permissions.canConfirm`과 같은 이름·판정). 확인 대기 목록에는 영역 리더가
   * 보기만 하는 할 일(같은 조직의 다른 영역)도 나오며 그 줄은 false — 확인 버튼과 일괄 확인 체크박스를 끈다
   * (눌러도 서버가 403, 일괄 확인에서는 그 건만 failed). 리더·관리자 역할이 없으면 항상 false.
   */
  canConfirm: boolean;
  /** 지금 확인 필요 해결 표시를 할 수 있는지(상세 `permissions.canResolveAttention`과 같은 판정). 확인 범위의 리더·관리자만 */
  canResolveAttention: boolean;
};

/** ATTENTION_RESOLVE: 확인 필요 해결 표시 (운영 측 23·26번, 메모 선택) */
export type TaskLogAction = "COMPLETE" | "CANCEL" | "REVIEW" | "REVIEW_CANCEL" | "MEMO" | "ATTENTION_RESOLVE";

export type TaskLog = {
  id: number;
  action: TaskLogAction;
  actor: Person;
  actorRole: Role;
  /** 대신 처리한 경우 원 담당자 */
  onBehalfOf: Person | null;
  at: string;
  memo: string | null;
};

/** 서버가 판단한 버튼 표시 여부. 화면은 이 값대로 보여 준다 */
export type TaskPermissions = {
  canComplete: boolean;
  canCancel: boolean;
  canConfirm: boolean;
  canCancelReview: boolean;
  canMemo: boolean;
  /** 공통 업무 「내가 맡기」: 맡은 사람이 없고 내가 그 과정 담당자일 때 */
  canClaim: boolean;
  /** 「맡기 취소」: 맡은 본인 또는 확인 범위의 리더·관리자 */
  canReleaseClaim: boolean;
  /** 「담당자 지정」: 확인 범위의 리더·관리자 */
  canAssignOwner: boolean;
  /** 「확인 필요 해결」: needsAttention이고 확인 범위의 리더·관리자. 담당자는 항상 false */
  canResolveAttention: boolean;
};

/** 상세·완료·취소·확인·메모·해결 응답. 버튼 표시는 목록의 canConfirm·canResolveAttention 대신 `permissions`를 쓴다 */
export type TaskDetail = Omit<Task, "canConfirm" | "canResolveAttention"> & {
  performer: string | null;
  system: string | null;
  linkedDocument: { id: number; title: string } | null;
  logs: TaskLog[];
  permissions: TaskPermissions;
};

/** 과정 길이 구분. 시작일~종료일 포함 일수 180일 이상이 LONG (서버가 계산) */
export type LengthType = "LONG" | "SHORT";

/** 과정 상태. 저장하지 않고 오늘 날짜로 서버가 계산한다 */
export type CourseStatus = "UPCOMING" | "ONGOING" | "ENDED";

/** 과정 담당자 한 명. 시스템에 없는 이메일이면 name이 null, exists가 false */
export type CourseAssignee = { email: string; name: string | null; exists: boolean };

export type Course = {
  id: number;
  /** 시스템 전체에서 유일한 외부 키 */
  externalKey: string;
  business: string;
  name: string;
  startDate: string;
  endDate: string;
  capacity: number | null;
  lengthType: LengthType;
  orgUnit: string;
  status: CourseStatus;
  /** 0~100. 지난 마감 중 완료 비율 (상시 업무 제외) */
  progress: number;
  /** 영역 이름 → 담당자 (영역 순서대로, 담당자 없는 영역은 []) */
  assignees: Record<string, CourseAssignee[]>;
  /** 예: UNASSIGNED_AREA:영역 1 / UNKNOWN_USER:이메일 / INACTIVE_USER:이메일 */
  warnings: string[];
};

/** 사업. 사업 전환·템플릿·과정 화면에서 이름으로 주고받는다 */
export type Business = { id: number; name: string; order: number; active: boolean };

/** 공휴일 출처: API(공공데이터 특일 정보) / MANUAL(관리자가 넣은 회사 휴무일 등) */
export type HolidaySource = "API" | "MANUAL";

export type Holiday = { id: number; date: string; name: string; source: HolidaySource };
