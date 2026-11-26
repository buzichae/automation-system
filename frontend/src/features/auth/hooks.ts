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

/**
 * 캐시는 여기서 비우지 않는다. 로그아웃 직후에 비우면 아직 화면에 있는 `useMe`가 다시 요청해
 * 401을 받고 「세션이 끊어졌습니다」 안내가 뜬다. 로그인 화면에 들어올 때 비운다(LoginPage).
 */
export function useLogout() {
  return useMutation({ mutationFn: logout });
}

/** 로그인 사용자·역할·담당 범위. 401이면 client.ts가 세션 만료 처리를 하므로 재시도하지 않는다. */
export function useMe() {
  return useQuery({ queryKey: authKeys.me(), queryFn: getMe, retry: false });
}
