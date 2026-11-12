import { create } from 'zustand';
import { persist } from 'zustand/middleware';

type BusinessState = {
  /** 지금 고른 사업 이름. null이면 전체 사업 (API의 business 파라미터를 보내지 않음) */
  business: string | null;
  setBusiness: (business: string | null) => void;
};

/**
 * 상단 사업 전환의 화면 상태. 사업 목록 자체는 서버 데이터라 `useBusinesses`(TanStack Query)로 받고,
 * 여기에는 고른 값만 둔다. 새로고침해도 유지되도록 localStorage에 저장한다.
 */
export const useBusinessStore = create<BusinessState>()(
  persist(
    (set) => ({
      business: null,
      setBusiness: (business) => set({ business }),
    }),
    { name: 'ax-portal:business' },
  ),
);
