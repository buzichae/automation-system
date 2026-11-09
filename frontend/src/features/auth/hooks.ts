import { useMutation, useQuery } from '@tanstack/react-query';
import { getMe, login, logout } from './api';
import { authKeys } from './keys';

export function useLogin() {
  return useMutation({ mutationFn: login });
}

export function useLogout() {
  return useMutation({ mutationFn: logout });
}

/** 로그인 사용자·역할·담당 범위. 401이면 client.ts가 세션 만료 처리를 하므로 재시도하지 않는다. */
export function useMe() {
  return useQuery({ queryKey: authKeys.me(), queryFn: getMe, retry: false });
}
