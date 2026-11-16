import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Paged } from '@/types/api';

/** 연동 API를 부르는 서비스 토큰의 권한. 지금 연동 API는 조회뿐이라 WRITE는 쓰이지 않는다 */
export type ApiClientScope = 'READ' | 'WRITE';

/** 폐기한 토큰은 목록에 REVOKED로 남는다 */
export type ApiClientStatus = 'ACTIVE' | 'REVOKED';

/** 서비스 토큰 한 건. 토큰 원문은 들어 있지 않다 */
export type ApiClient = {
  id: number;
  name: string;
  scope: ApiClientScope;
  /** 허용 사업 이름. 빈 배열이면 모든 사업 */
  businesses: string[];
  createdAt: string;
  lastUsedAt: string | null;
  status: ApiClientStatus;
};

export type ApiClientInput = {
  name: string;
  scope: ApiClientScope;
  /** 빈 배열이거나 생략하면 모든 사업 */
  businesses?: string[];
};

/**
 * 발급 응답. `token`은 **이 응답에서 한 번만** 볼 수 있고(서버는 해시만 저장) 목록에는 없다.
 * 화면에서 한 번 보여 준 뒤에는 어디에도 남기지 않는다(상태·저장소·로그·캐시).
 */
export type IssuedApiClient = ApiClient & { token: string };

export type ApiClientsQuery = { page?: number; size?: number };

/** 연동 API 호출 기록 한 줄 */
export type ApiClientLog = {
  id: number;
  clientId: number | null;
  clientName: string;
  at: string;
  method: string;
  path: string;
  statusCode: number;
};

export type ApiClientLogsQuery = {
  /** 토큰 ID */
  clientId?: number;
  /** 날짜 범위 YYYY-MM-DD */
  from?: string;
  to?: string;
  page?: number;
  size?: number;
};

/** 서비스 토큰 발급(관리자). 응답의 token은 한 번만 보여 준다 */
export function issueApiClient(input: ApiClientInput) {
  return api<IssuedApiClient>('/admin/api-clients', { method: 'POST', body: JSON.stringify(input) });
}

export function getApiClients(query: ApiClientsQuery = {}) {
  return api<Paged<ApiClient>>(`/admin/api-clients${toQueryString(query)}`);
}

/** 폐기하면 그 토큰으로 연동 API를 부를 때 401이 된다. 목록에는 REVOKED로, 호출 기록은 그대로 남는다 */
export function revokeApiClient(id: number) {
  return api<void>(`/admin/api-clients/${id}`, { method: 'DELETE' });
}

export function getApiClientLogs(query: ApiClientLogsQuery = {}) {
  return api<Paged<ApiClientLog>>(`/admin/api-clients/logs${toQueryString(query)}`);
}
