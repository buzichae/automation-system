const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'] as const;

/** "2026-11-13" → "금". 시간대 변환을 피하려고 UTC로 계산한다 */
export function weekdayLabel(date: string) {
  const [y, m, d] = date.split('-').map(Number);
  return WEEKDAYS[new Date(Date.UTC(y, m - 1, d)).getUTCDay()];
}

/** 날짜 칸의 `max`. 브라우저 날짜 칸은 연도를 6자리까지 받으므로 4자리로 막는다 */
export const DATE_INPUT_MAX = '9999-12-31';

/** "YYYY-MM-DD" 형식이고 달력에 있는 날짜인지. 6자리 연도·"2026-02-30"·빈 값은 false */
export function isValidDate(value: string) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const [y, m, d] = value.split('-').map(Number);
  const date = new Date(Date.UTC(y, m - 1, d));
  return date.getUTCFullYear() === y && date.getUTCMonth() === m - 1 && date.getUTCDate() === d;
}
