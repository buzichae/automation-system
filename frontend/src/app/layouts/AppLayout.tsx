import { Outlet } from 'react-router';
import { ChatWidget } from '@/features/ask';
import { useMe } from '@/features/auth';
import { FeedDrawer } from '@/features/leader';
import { TaskDetailPanel } from '@/features/tasks';
import { SideNav } from './SideNav';
import { TopBar } from './TopBar';

/**
 * 로그인 후 화면의 바깥 프레임: 상단 바 + 사이드 메뉴 + 본문 카드 + 할 일 상세 패널 + 챗봇 (+ 리더·관리자는 처리 기록 서랍) (시안 기준).
 * 넓은 화면에서는 상단 바·사이드 메뉴를 고정하고 본문만 스크롤한다(사이드 메뉴의 로그아웃이 늘 아래에 보이도록).
 */
export function AppLayout() {
  const { data: me } = useMe();
  const isLeader = (me?.user.roles ?? []).some((r) => r.role === 'LEADER' || r.role === 'ADMIN');

  return (
    <div className="min-h-screen w-full flex flex-col bg-zinc-100 dark:bg-brand-bg-dark text-zinc-900 dark:text-greyscale-50 lg:h-screen lg:overflow-hidden">
      <TopBar />
      <div className="flex flex-1 flex-col lg:min-h-0 lg:flex-row">
        <SideNav />
        <main className="flex flex-1 flex-col min-w-0 p-4 lg:overflow-y-auto lg:pl-[52px] lg:pr-[59px] lg:pt-[37px] lg:pb-0">
          <div className="flex-1 bg-white dark:bg-brand-dark-card rounded-sm shadow-[0px_0px_6px_0px_rgba(0,0,0,0.25)] p-4 lg:p-[62px] lg:pt-12">
            <Outlet />
          </div>
        </main>
      </div>
      {isLeader && <FeedDrawer />}
      <TaskDetailPanel />
      <ChatWidget />
    </div>
  );
}
