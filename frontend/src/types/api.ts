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
