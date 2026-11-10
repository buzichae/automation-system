import { useQuery } from '@tanstack/react-query';
import { getAreas, getOrgUnits } from './api';
import { masterKeys } from './keys';

/** 기준 정보는 자주 바뀌지 않으므로 오래 캐시한다 */
const STALE_TIME = 5 * 60 * 1000;

export function useOrgUnits() {
  return useQuery({ queryKey: masterKeys.orgUnits(), queryFn: getOrgUnits, staleTime: STALE_TIME });
}

export function useAreas() {
  return useQuery({ queryKey: masterKeys.areas(), queryFn: getAreas, staleTime: STALE_TIME });
}
