import type { AuditQuery } from './api';

export const systemKeys = {
  settings: () => ['admin', 'settings'] as const,
  audit: (query: AuditQuery) => ['admin', 'audit', 'list', query] as const,
};
