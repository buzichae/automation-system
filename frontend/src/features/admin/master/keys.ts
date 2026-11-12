export const masterKeys = {
  orgUnits: () => ['master', 'org-units'] as const,
  areas: () => ['master', 'areas'] as const,
  businesses: () => ['master', 'businesses'] as const,
  holidays: (year?: number) => ['master', 'holidays', year ?? null] as const,
  /** 연도와 상관없이 공휴일 목록 전체 */
  holidaysAll: () => ['master', 'holidays'] as const,
  holidayImpact: (date: string) => ['master', 'holiday-impact', date] as const,
  holidaySyncStatus: () => ['master', 'holiday-sync-status'] as const,
};
