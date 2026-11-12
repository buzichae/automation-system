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

/** 마감 계산에 쓰는 공휴일·회사 휴무일. year가 없으면 서버가 올해로 본다 */
export function getHolidays(year?: number) {
  return api<{ items: Holiday[] }>(`/holidays${toQueryString({ year })}`);
}
