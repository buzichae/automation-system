import { ChevronLeft, ChevronRight } from 'lucide-react';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { useUrlParam } from '@/lib/url-state';
import { cn } from '@/lib/utils';
import { useBusinessStore } from '@/stores/business';
import type { TaskLogAction } from '@/types/api';
import { useLeaderFeed } from '../hooks';

/** 서랍에 보일 최근 처리 기록 수 */
const FEED_SIZE = 30;

const ACTION: Record<TaskLogAction, { label: string; className: string }> = {
  COMPLETE: { label: '완료', className: 'text-orange-600' },
  REVIEW: { label: '확인', className: 'text-sky-500' },
  // 아래 넷은 시안에 없어 회색으로 둔다
  CANCEL: { label: '완료 취소', className: 'text-zinc-600 dark:text-greyscale-400' },
  REVIEW_CANCEL: { label: '확인 취소', className: 'text-zinc-600 dark:text-greyscale-400' },
  MEMO: { label: '메모', className: 'text-zinc-600 dark:text-greyscale-400' },
  ATTENTION_RESOLVE: { label: '확인 필요 해결', className: 'text-zinc-600 dark:text-greyscale-400' },
};

/** "2026-10-30T17:05:00" → "10/30 17:05" (시간대 변환 없이 문자열만 자른다) */
function shortDateTime(at: string) {
  return `${at.slice(5, 7)}/${at.slice(8, 10)} ${at.slice(11, 16)}`;
}

const handle =
  'flex h-16 w-5 items-center justify-center rounded-l-xl border-y border-l border-neutral-400 bg-white dark:bg-brand-dark-card text-neutral-700 dark:text-greyscale-300 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600';

/**
 * 리더·관리자 화면 오른쪽 끝의 「처리 기록」 서랍 (시안 기준). 접혀 있으면 손잡이만 보이고, 펼치면 502px 패널이 나온다.
 * 열림 상태는 주소 쿼리 `?feed=open`. 줄을 누르면 그 할 일의 상세 패널을 연다.
 */
export function FeedDrawer() {
  const [feed, setFeed] = useUrlParam('feed');
  const open = feed === 'open';

  if (!open) {
    return (
      <button type="button" onClick={() => setFeed('open')} aria-label="처리 기록 열기" aria-expanded={false} className={cn(handle, 'fixed right-px top-[159px] z-20')}>
        <ChevronLeft aria-hidden="true" className="h-4 w-2.5" strokeWidth={3} />
      </button>
    );
  }

  return (
    <div className="fixed right-0 top-[76px] z-20 flex items-start">
      <button type="button" onClick={() => setFeed(null)} aria-label="처리 기록 닫기" aria-expanded className={cn(handle, 'mt-[83px] shrink-0')}>
        <ChevronRight aria-hidden="true" className="h-4 w-2.5" strokeWidth={3} />
      </button>
      <section
        aria-label="처리 기록"
        className="ml-px h-[995px] max-h-[calc(100vh-85px)] w-[502px] max-w-[calc(100vw-3rem)] overflow-y-auto rounded-l-xl bg-white dark:bg-brand-dark-card px-[27px] pb-10 pt-16 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)]"
      >
        <h2 className="inline-block border-b border-black dark:border-greyscale-50 pb-1 text-lg font-bold leading-6 text-zinc-900 dark:text-greyscale-50">
          처리 기록
        </h2>
        <FeedList />
      </section>
    </div>
  );
}

/** 펼쳤을 때만 불러온다 */
function FeedList() {
  const business = useBusinessStore((s) => s.business) ?? undefined;
  const [, setTaskParam] = useUrlParam('task');
  const feed = useLeaderFeed({ business, size: FEED_SIZE });
  const items = feed.data?.items;

  return (
    // 시안: 목록은 패널 위에서 136px, 너비 384px(w-96)
    <div className="mt-[43px] w-96 max-w-full">
      {feed.isPending ? (
        <LoadingState label="처리 기록을 불러오는 중" rows={4} />
      ) : feed.isError ? (
        <ErrorState title="처리 기록을 불러오지 못했어요." onRetry={() => void feed.refetch()} />
      ) : !items || items.length === 0 ? (
        <p className="text-base font-medium leading-6 text-zinc-600 dark:text-greyscale-400">아직 처리 기록이 없어요.</p>
      ) : (
        <ul className="flex flex-col gap-4">
          {items.map((item) => (
            <li key={item.logId} className="flex flex-col gap-1.5 border-b border-neutral-700 dark:border-greyscale-500 pb-1.5">
              <button
                type="button"
                onClick={() => setTaskParam(String(item.task.id))}
                className="flex items-center justify-between gap-3 text-left cursor-pointer rounded-sm focus-visible:outline-2 focus-visible:outline-orange-600"
              >
                <span className="flex min-w-0 items-center gap-1.5 text-lg leading-7">
                  <span className={cn('shrink-0 font-bold', ACTION[item.action].className)}>{ACTION[item.action].label}</span>
                  <span className="truncate font-medium text-black dark:text-greyscale-50">{item.task.name}</span>
                </span>
                <span className="flex shrink-0 items-center gap-1 text-xs font-semibold leading-5 text-zinc-600 dark:text-greyscale-400">
                  <span>{item.actor.name ?? item.actor.email}</span>
                  <span aria-hidden="true">•</span>
                  <time dateTime={item.at}>{shortDateTime(item.at)}</time>
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
