export const masterKeys = {
  orgUnits: () => ['master', 'org-units'] as const,
  areas: () => ['master', 'areas'] as const,
  businesses: () => ['master', 'businesses'] as const,
  holidays: (year?: number) => ['master', 'holidays', year ?? null] as const,
};
