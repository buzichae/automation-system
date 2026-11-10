import type { MyTasksQuery } from './api';

export const tasksKeys = {
  all: ['tasks'] as const,
  home: (business?: string) => ['tasks', 'home', 'assignee', business ?? null] as const,
  my: (query: MyTasksQuery) => ['tasks', 'my', query] as const,
  detail: (id: number) => ['tasks', 'detail', id] as const,
};
