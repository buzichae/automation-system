import { LoadingState } from '@/components/common/LoadingState';
import { useMe } from '@/features/auth';
import { AdminUserManagementPage } from './AdminUserManagementPage';
import { LeaderApprovalPage } from './LeaderApprovalPage';

/** `/admin/users`: 관리자는 「사용자와 승인」, 리더는 「가입 승인」 시안 화면을 본다 */
export function AdminUsersPage() {
  const me = useMe();
  if (me.isPending) return <LoadingState label="불러오는 중" rows={3} />;
  const isAdmin = (me.data?.user.roles ?? []).some((r) => r.role === 'ADMIN');
  return isAdmin ? <AdminUserManagementPage /> : <LeaderApprovalPage />;
}
