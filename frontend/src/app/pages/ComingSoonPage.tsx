import { EmptyState } from '@/components/common/EmptyState';

type ComingSoonPageProps = {
  title: string;
};

/** 임시 화면: 해당 화면을 만들기 전까지 사이드 메뉴 경로가 404가 되지 않게 자리만 잡는다 */
export function ComingSoonPage({ title }: ComingSoonPageProps) {
  return <EmptyState title={title} description="이 화면은 준비 중이에요." />;
}
