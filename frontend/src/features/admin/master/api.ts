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

/** 휴무일 영향 미리보기: 그 날짜가 쉬는 날이 되면(또는 풀리면) 마감이 바뀌는 미완료 할 일 수 */
/** holiday: 그 날짜가 이미 쉬는 날인지. true면 affectedTasks는 쉬는 날이 풀릴 때 바뀌는 수 */
export type HolidayImpact = { date: string; holiday: boolean; affectedTasks: number };

export type HolidayInput = { date: string; name: string };

/** 등록한 휴무일. 영향받은 미완료 할 일의 마감은 서버가 다시 계산한다 */
export type HolidayCreated = Holiday & { recalculatedTasks: number };

/** 삭제한 휴무일. 풀린 뒤 다시 계산한 미완료 할 일 수 */
export type HolidayDeleted = { id: number; date: string; recalculatedTasks: number };

/** 공공데이터 특일 정보 API로 갱신한 결과. API 출처 행만 덮어쓰고 수동 등록은 유지한다 */
export type HolidaySyncResult = {
  /** 성공만 온다. 실패는 502 HOLIDAY_SYNC_FAILED(기존 목록 유지) */
  result: 'SUCCESS';
  added: number;
  removed: number;
  ranAt: string;
  recalculatedTasks: number;
};

/** 마지막 자동 갱신 결과와 API 키 설정 여부 */
export type HolidaySyncStatus = {
  lastRunAt: string | null;
  result: 'SUCCESS' | 'FAILED' | null;
  message: string | null;
  keyConfigured: boolean;
};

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

/** 등록·삭제 전에 영향받는 미완료 할 일 수를 미리 보여 주는 데 쓴다 */
export function getHolidayImpact(date: string) {
  return api<HolidayImpact>(`/admin/holidays/impact${toQueryString({ date })}`);
}

/** 회사 휴무일 추가(수동). 같은 날짜가 이미 있으면 409 HOLIDAY_DUPLICATE */
export function createHoliday(input: HolidayInput) {
  return api<HolidayCreated>('/admin/holidays', { method: 'POST', body: JSON.stringify(input) });
}

/** 수동 등록한 휴무일 삭제. 공휴일(API 출처)은 삭제할 수 없다(403 HOLIDAY_READONLY) */
export function deleteHoliday(id: number) {
  return api<HolidayDeleted>(`/admin/holidays/${id}`, { method: 'DELETE' });
}

/** 공휴일을 즉시 갱신한다. 실패하면 기존 목록을 유지하고 502 HOLIDAY_SYNC_FAILED */
export function syncHolidays() {
  return api<HolidaySyncResult>('/admin/holidays/sync', { method: 'POST' });
}

export function getHolidaySyncStatus() {
  return api<HolidaySyncStatus>('/admin/holidays/sync-status');
}
