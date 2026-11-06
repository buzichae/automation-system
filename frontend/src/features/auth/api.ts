import { api } from '@/lib/api/client';
import type { User } from '@/types/api';

export type LoginInput = { email: string; password: string };

export function login(input: LoginInput) {
  return api<{ user: User }>('/auth/login', { method: 'POST', body: JSON.stringify(input) });
}

export function logout() {
  return api<void>('/auth/logout', { method: 'POST' });
}

export function getMe() {
  return api<{ user: User }>('/me');
}
