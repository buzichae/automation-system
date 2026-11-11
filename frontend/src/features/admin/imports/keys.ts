import type { ImportsQuery } from './api';

export const importsKeys = {
  all: ['admin', 'imports'] as const,
  list: (query: ImportsQuery) => ['admin', 'imports', 'list', query] as const,
};
