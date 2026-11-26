import type { BaseDateType } from './api';

/** 기준일 종류 화면 문구 (템플릿 목록·등록 팝업에서 같이 쓴다) */
export const BASE_LABEL: Record<BaseDateType, string> = {
  START_DATE: '시작일',
  END_DATE: '종료일',
  MONTHLY_CYCLE_END: '월주기종료일',
  ALWAYS: '상시',
};
