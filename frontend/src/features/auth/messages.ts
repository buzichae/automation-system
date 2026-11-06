import { ApiError } from '@/lib/api/errors';

/** 서버 오류 코드 → 시안 문구 */
const LOGIN_ERROR_TEXT: Record<string, string> = {
  INVALID_CREDENTIALS: '이메일과 비밀번호가 일치하지 않습니다.',
  DOMAIN_NOT_ALLOWED: '허용되지 않은 도메인입니다.',
  ACCOUNT_INACTIVE: '비활성화된 계정입니다.',
};

export function loginErrorText(e: unknown): string {
  if (e instanceof ApiError) return LOGIN_ERROR_TEXT[e.code] ?? e.message;
  return '로그인에 실패했어요. 잠시 후 다시 시도해 주세요.';
}

/** 세션 만료/비활성 계정 응답으로 로그인 화면에 돌아왔을 때 보이는 안내 문구 */
export const SESSION_EXPIRED_NOTICE = '세션이 끊어졌습니다. 다시 로그인해 주세요.';
