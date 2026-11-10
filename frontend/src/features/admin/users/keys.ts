import type { UsersQuery } from './api';

export const usersKeys = {
  all: ['admin', 'users'] as const,
  list: (query: UsersQuery) => ['admin', 'users', 'list', query] as const,
};
