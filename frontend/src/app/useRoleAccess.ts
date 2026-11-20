import { useMe } from '@/features/auth';

/** 로그인 사용자의 역할로 본 화면 묶음. 관리자는 리더 화면도 본다 (사이드 메뉴와 라우트 가드가 같이 쓴다) */
export function useRoleAccess() {
  const { data } = useMe();
  const roles = data?.user.roles.map((r) => r.role) ?? [];
  const admin = roles.includes('ADMIN');
  return { admin, leader: admin || roles.includes('LEADER') };
}
