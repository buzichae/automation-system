const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'] as const;

/** "2026-11-13" → "금". 시간대 변환을 피하려고 UTC로 계산한다 */
export function weekdayLabel(date: string) {
  const [y, m, d] = date.split('-').map(Number);
  return WEEKDAYS[new Date(Date.UTC(y, m - 1, d)).getUTCDay()];
}
