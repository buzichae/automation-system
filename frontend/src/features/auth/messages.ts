import { ApiError } from '@/lib/api/errors';

/** 서버 오류 코드 → 시안 문구 */
const LOGIN_ERROR_TEXT: Record<string, string> = {
  INVALID_CREDENTIALS: '이메일과 비밀번호가 일치하지 않습니다.',
};

export function loginErrorText(e: unknown): string {
  if (e instanceof ApiError) return LOGIN_ERROR_TEXT[e.code] ?? e.message;
  return '로그인에 실패했어요. 잠시 후 다시 시도해 주세요.';
}
