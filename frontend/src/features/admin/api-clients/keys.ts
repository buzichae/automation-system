import type { ApiClientLogsQuery, ApiClientsQuery } from './api';

export const apiClientsKeys = {
  all: ['admin', 'api-clients'] as const,
  list: (query: ApiClientsQuery) => ['admin', 'api-clients', 'list', query] as const,
  logs: (query: ApiClientLogsQuery) => ['admin', 'api-clients', 'logs', query] as const,
};
