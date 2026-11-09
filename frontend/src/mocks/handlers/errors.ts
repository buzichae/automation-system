import { HttpResponse } from 'msw';

/** 백엔드 공통 오류 형식 { error: { code, message, fields } } */
export function fail(status: number, code: string, message: string) {
  return HttpResponse.json({ error: { code, message, fields: [] } }, { status });
}
