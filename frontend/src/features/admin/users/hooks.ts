import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { approveUser, getUsers, rejectUser, replaceUserRoles } from './api';
import type { ApproveInput, UsersQuery } from './api';
import type { RoleAssignment } from '@/types/api';
import { usersKeys } from './keys';

export function useUsers(query: UsersQuery = {}) {
  return useQuery({
    queryKey: usersKeys.list(query),
    queryFn: () => getUsers(query),
    placeholderData: keepPreviousData,
  });
}

/** 승인·거절·역할 변경 뒤에는 사용자 목록을 다시 불러온다 */
function useInvalidateUsers() {
  const queryClient = useQueryClient();
  return () => queryClient.invalidateQueries({ queryKey: usersKeys.all });
}

export function useApproveUser() {
  const invalidate = useInvalidateUsers();
  return useMutation({
    mutationFn: ({ id, ...input }: { id: number } & ApproveInput) => approveUser(id, input),
    onSuccess: invalidate,
  });
}

export function useRejectUser() {
  const invalidate = useInvalidateUsers();
  return useMutation({
    mutationFn: ({ id, reason }: { id: number; reason?: string }) => rejectUser(id, reason),
    onSuccess: invalidate,
  });
}

export function useReplaceUserRoles() {
  const invalidate = useInvalidateUsers();
  return useMutation({
    mutationFn: ({ id, roles }: { id: number; roles: RoleAssignment[] }) =>
      replaceUserRoles(id, roles),
    onSuccess: invalidate,
  });
}
