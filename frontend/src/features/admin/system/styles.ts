/** 시안(11/22) 4칸의 칸 · 칸 제목 · 칸 설명 · 칸 안 작은 입력·버튼 */
export const card =
  'flex min-w-0 flex-col rounded-xl border border-greyscale-200 dark:border-greyscale-700 bg-greyscale-50 dark:bg-brand-dark-card px-7 pb-6 pt-7';
export const cardTitle = 'text-xl font-bold leading-7 text-brand-black dark:text-greyscale-50';
export const cardDesc = 'text-body-caption text-greyscale-600 dark:text-greyscale-400';
export const cardLabel = 'text-body-medium-2 text-greyscale-600 dark:text-greyscale-400';
export const cardField =
  'h-8 w-full rounded-sm border border-greyscale-300 dark:border-greyscale-600 bg-white dark:bg-greyscale-800 px-2 text-body-medium-1 text-brand-black dark:text-greyscale-50 focus-visible:outline-2 focus-visible:outline-orange-600';
export const cardButton =
  'rounded-md px-2.5 py-1 text-body-semibold-2 whitespace-nowrap cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
/** 칸 안의 흰 테두리 버튼(내보내기·폐기) */
export const cardButtonPlain = 'border border-greyscale-300 dark:border-greyscale-600 bg-white dark:bg-greyscale-800 text-brand-black dark:text-greyscale-50';

/** 4칸 아래 「추가 설정」 묶음 (시안 없음 — 다른 관리자 화면·팝업 모양을 따른다) */
export const sectionTitle = 'text-lg font-bold leading-7 text-neutral-700 dark:text-stone-300';
export const label = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-stone-400';
export const field =
  'h-9 w-full rounded-sm bg-stone-200 dark:bg-zinc-700 px-2 text-base font-medium leading-6 text-zinc-900 dark:text-stone-50 focus-visible:outline-2 focus-visible:outline-orange-600';
export const button =
  'rounded-lg px-3 py-1 text-lg font-bold leading-7 text-white whitespace-nowrap cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
export const text = 'font-medium text-zinc-900 dark:text-stone-50';
export const muted = 'font-medium text-neutral-700 dark:text-stone-300';
export const notice = 'text-base font-medium text-zinc-600 dark:text-stone-400';
export const alert = 'text-base font-medium text-red-800 dark:text-red-300';

/** "2026-11-16T10:20:30+09:00" → "2026-11-16 10:20" (시간대 변환 없이 문자열만 자른다) */
export function dateTime(value: string | null) {
  return value ? value.replace('T', ' ').slice(0, 16) : '-';
}
