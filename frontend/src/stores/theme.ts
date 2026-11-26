import { create } from 'zustand';
import { persist } from 'zustand/middleware';

export type Theme = 'light' | 'dark';

type ThemeState = {
  theme: Theme;
  toggleTheme: () => void;
};

/** 처음 방문이면 운영체제 설정을 따른다 */
function initialTheme(): Theme {
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

/** 라이트·다크 모드 화면 상태. 새로고침해도 유지되도록 localStorage에 저장한다 */
export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      theme: initialTheme(),
      toggleTheme: () => set((s) => ({ theme: s.theme === 'dark' ? 'light' : 'dark' })),
    }),
    { name: 'ax-portal:theme' },
  ),
);

/** `<html class="dark">`를 저장된 테마에 맞춘다. 앱을 그리기 전에 한 번 부르면 이후 변경도 따라간다 */
export function syncThemeClass() {
  const apply = (theme: Theme) => document.documentElement.classList.toggle('dark', theme === 'dark');
  apply(useThemeStore.getState().theme);
  return useThemeStore.subscribe((s) => apply(s.theme));
}
