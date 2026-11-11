import type { AdminCoursesQuery } from './api';

export const adminCoursesKeys = {
  all: ['admin', 'courses'] as const,
  list: (query: AdminCoursesQuery) => ['admin', 'courses', 'list', query] as const,
};
