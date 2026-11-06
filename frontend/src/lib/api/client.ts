import { env } from "@/config/env";
import { ApiError } from "./errors";
import { notifySessionExpired } from "./session";

/** 세션 만료·비활성 계정 응답 — 로그인 화면으로 보낸다 (CLAUDE.md: 401/비활성 응답) */
const SESSION_EXPIRED_CODES = new Set(["UNAUTHENTICATED", "ACCOUNT_INACTIVE"]);

/** 모든 API 호출은 이 함수를 거친다. (토큰 갱신 방식은 백엔드와 확정 후 추가) */
export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await fetch(`${env.basePath}/api${path}`, {
    ...init,
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      "X-Requested-With": "fetch",
      ...init.headers,
    },
  });

  if (res.status === 204) return undefined as T;

  const body: unknown = await res.json().catch(() => null);
  if (!res.ok) {
    const e = (body as { error?: { code?: string; message?: string } } | null)
      ?.error;
    const code = e?.code ?? "UNKNOWN";
    if (SESSION_EXPIRED_CODES.has(code)) notifySessionExpired();
    throw new ApiError(res.status, code, e?.message ?? "요청에 실패했어요.");
  }
  return body as T;
}
