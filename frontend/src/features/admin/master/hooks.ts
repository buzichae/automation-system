import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { tasksKeys } from '@/features/tasks';
import {
  createArea,
  createBusiness,
  createOrgUnit,
  getAreas,
  getBusinesses,
  getHolidays,
  getOrgUnits,
  updateArea,
  updateBusiness,
  updateOrgUnit,
} from './api';
import type { AreaPatch, BusinessPatch, OrgUnitPatch } from './api';
import { masterKeys } from './keys';

/** 기준 정보는 자주 바뀌지 않으므로 오래 캐시한다 */
const STALE_TIME = 5 * 60 * 1000;

export function useOrgUnits() {
  return useQuery({ queryKey: masterKeys.orgUnits(), queryFn: getOrgUnits, staleTime: STALE_TIME });
}

export function useAreas() {
  return useQuery({ queryKey: masterKeys.areas(), queryFn: getAreas, staleTime: STALE_TIME });
}

export function useBusinesses() {
  return useQuery({ queryKey: masterKeys.businesses(), queryFn: getBusinesses, staleTime: STALE_TIME });
}

export function useHolidays(year?: number) {
  return useQuery({ queryKey: masterKeys.holidays(year), queryFn: () => getHolidays(year), staleTime: STALE_TIME });
}

/**
 * 사업·영역·조직 단위는 다른 화면이 이름으로 가져다 쓴다(과정의 조직 단위·담당자 영역, 템플릿의 사업·영역,
 * 사용자의 소속). 이름이나 사용 여부가 바뀌면 관리용 쿼리(['admin', …]), 기준 정보(['master', …]),
 * 할 일·조회용 과정(tasksKeys.all)이 모두 어긋나므로 함께 다시 불러온다.
 * ['admin']으로 한꺼번에 무효화하는 것은 master가 users·courses·templates를 직접 가져오면 서로 순환하기 때문이다.
 */
function useInvalidateMaster() {
  const queryClient = useQueryClient();
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: ['master'] }),
      queryClient.invalidateQueries({ queryKey: ['admin'] }),
      queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
    ]);
}

export function useCreateBusiness() {
  const invalidate = useInvalidateMaster();
  return useMutation({ mutationFn: createBusiness, onSuccess: invalidate });
}

export function useUpdateBusiness() {
  const invalidate = useInvalidateMaster();
  return useMutation({
    mutationFn: ({ id, patch }: { id: number; patch: BusinessPatch }) => updateBusiness(id, patch),
    onSuccess: invalidate,
  });
}

/** 영역을 추가하면 과정 응답의 assignees 키, 과정 등록 폼, 가져오기 양식 열이 함께 늘어난다 */
export function useCreateArea() {
  const invalidate = useInvalidateMaster();
  return useMutation({ mutationFn: createArea, onSuccess: invalidate });
}

export function useUpdateArea() {
  const invalidate = useInvalidateMaster();
  return useMutation({
    mutationFn: ({ id, patch }: { id: number; patch: AreaPatch }) => updateArea(id, patch),
    onSuccess: invalidate,
  });
}

export function useCreateOrgUnit() {
  const invalidate = useInvalidateMaster();
  return useMutation({ mutationFn: createOrgUnit, onSuccess: invalidate });
}

export function useUpdateOrgUnit() {
  const invalidate = useInvalidateMaster();
  return useMutation({
    mutationFn: ({ id, patch }: { id: number; patch: OrgUnitPatch }) => updateOrgUnit(id, patch),
    onSuccess: invalidate,
  });
}
