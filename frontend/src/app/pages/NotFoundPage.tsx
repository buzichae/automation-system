import { EmptyState } from '@/components/common/EmptyState';
import { HomeLink } from '../guards';

/** 없는 주소 (시안 없음 — 빈 상태 모양으로 임시). 로그인한 사용자에게 앱 틀 안에서 보인다 */
export function NotFoundPage() {
  return <EmptyState title="찾는 화면이 없어요." description="주소가 바뀌었거나 없는 화면이에요." action={<HomeLink />} />;
}
