import { api } from '@/lib/api/client';
import type { Area, OrgUnit } from '@/types/api';

export function getOrgUnits() {
  return api<{ items: OrgUnit[] }>('/org-units');
}

export function getAreas() {
  return api<{ items: Area[] }>('/areas');
}
