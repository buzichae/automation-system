/** 시스템 화면 안에서 같이 쓰는 모양 (시안이 없어 다른 관리자 화면·팝업 모양을 따른다) */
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
