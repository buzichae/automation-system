import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Area, Business, Holiday, OrgUnit } from '@/types/api';

export function getOrgUnits() {
  return api<{ items: OrgUnit[] }>('/org-units');
}

export function getAreas() {
  return api<{ items: Area[] }>('/areas');
}

/** 상단 사업 전환에 쓰는 사업 목록 (페이지 없이 전체) */
export function getBusinesses() {
  return api<{ items: Business[] }>('/businesses');
}

/** 등록·수정 요청 공통: 삭제 대신 active=false로 끈다. order는 화면 순서 */
export type BusinessInput = { name: string; order?: number; active?: boolean };
/** 수정은 바뀐 필드만 보낸다 */
export type BusinessPatch = Partial<BusinessInput>;

export type AreaInput = {
  /** 등록 후 변경할 수 없다. 가져오기 CSV 열 이름이 `assignee_<코드>`가 된다 */
  code: string;
  name: string;
  order?: number;
  /** 다른 영역 열람 허용 */
  canViewOtherAreas?: boolean;
  /** 대리 사용 여부 */
  delegationEnabled?: boolean;
  active?: boolean;
};
/** 수정은 바뀐 필드만 보내고, 코드는 바꿀 수 없다 */
export type AreaPatch = Partial<Omit<AreaInput, 'code'>>;

export type OrgUnitInput = {
  name: string;
  order?: number;
  active?: boolean;
  /** 전체 공개(폐쇄된 조직): 모든 리더에게 보이고 담당자에게는 보이지 않는다 */
  isPublic?: boolean;
};
export type OrgUnitPatch = Partial<OrgUnitInput>;

/** 마감 계산에 쓰는 공휴일·회사 휴무일. year가 없으면 서버가 올해로 본다 */
export function getHolidays(year?: number) {
  return api<{ items: Holiday[] }>(`/holidays${toQueryString({ year })}`);
}

export function createBusiness(input: BusinessInput) {
  return api<Business>('/admin/businesses', { method: 'POST', body: JSON.stringify(input) });
}

export function updateBusiness(id: number, patch: BusinessPatch) {
  return api<Business>(`/admin/businesses/${id}`, { method: 'PATCH', body: JSON.stringify(patch) });
}

export function createArea(input: AreaInput) {
  return api<Area>('/admin/areas', { method: 'POST', body: JSON.stringify(input) });
}

export function updateArea(id: number, patch: AreaPatch) {
  return api<Area>(`/admin/areas/${id}`, { method: 'PATCH', body: JSON.stringify(patch) });
}

export function createOrgUnit(input: OrgUnitInput) {
  return api<OrgUnit>('/admin/org-units', { method: 'POST', body: JSON.stringify(input) });
}

export function updateOrgUnit(id: number, patch: OrgUnitPatch) {
  return api<OrgUnit>(`/admin/org-units/${id}`, { method: 'PATCH', body: JSON.stringify(patch) });
}
