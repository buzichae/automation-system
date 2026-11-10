export type UserStatus = "ACTIVE" | "PENDING" | "INACTIVE";
export type Role = "ASSIGNEE" | "LEADER" | "ADMIN" | "VIEWER";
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
