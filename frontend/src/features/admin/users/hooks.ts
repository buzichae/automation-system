import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { adminCoursesKeys } from '@/features/admin/courses';
import { tasksKeys } from '@/features/tasks';
import { approveUser, createUser, getUsers, rejectUser, replaceUserRoles, updateUser } from './api';
import type { ApproveInput, CreateUserInput, UserPatch, UsersQuery } from './api';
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

/**
 * 사용자 미리 등록. 같은 이메일의 빈 과정 담당 자리가 이 사람에게 연결되므로
 * 사용자 목록과 함께 관리용 과정·할 일 쿼리도 다시 불러온다.
 */
export function useCreateUser() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: CreateUserInput) => createUser(input),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: usersKeys.all }),
        queryClient.invalidateQueries({ queryKey: adminCoursesKeys.all }),
        queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
      ]),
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

/**
 * 이름·소속·상태 수정. 비활성 처리한 사용자가 남아 있는 과정은 경고(INACTIVE_USER)가 생기고 담당 과정·할 일에도
 * 이름이 보이므로 사용자 목록뿐 아니라 관리용 과정과 할 일 쿼리도 다시 불러온다.
 */
export function useUpdateUser() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, patch }: { id: number; patch: UserPatch }) => updateUser(id, patch),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: usersKeys.all }),
        queryClient.invalidateQueries({ queryKey: adminCoursesKeys.all }),
        queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
      ]),
  });
}
