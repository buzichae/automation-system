import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getMe, login, logout } from './api';
import { authKeys } from './keys';

export function useLogin() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: login,
    // 로그인 응답이 곧 내 정보이므로 /me를 한 번 더 부르지 않는다
    onSuccess: (data) => queryClient.setQueryData(authKeys.me(), data),
  });
}

export function useLogout() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: logout,
    // 다음 사용자에게 이전 사용자의 데이터가 보이지 않게 캐시를 모두 비운다
    onSuccess: () => queryClient.clear(),
  });
}

/** 로그인 사용자·역할·담당 범위. 401이면 client.ts가 세션 만료 처리를 하므로 재시도하지 않는다. */
export function useMe() {
  return useQuery({ queryKey: authKeys.me(), queryFn: getMe, retry: false });
}
