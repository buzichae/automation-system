import { env } from "@/config/env";
import { ApiError } from "./errors";
import { notifySessionExpired } from "./session";

/** 세션 만료·비활성 계정 응답 — 로그인 화면으로 보낸다 (CLAUDE.md: 401/비활성 응답) */
const SESSION_EXPIRED_CODES = new Set(["UNAUTHENTICATED", "ACCOUNT_INACTIVE"]);

const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);
const CSRF_COOKIE = "XSRF-TOKEN";
const CSRF_HEADER = "X-XSRF-TOKEN";

function readCsrfToken(): string | null {
  const hit = document.cookie.split("; ").find((c) => c.startsWith(`${CSRF_COOKIE}=`));
  return hit ? decodeURIComponent(hit.slice(CSRF_COOKIE.length + 1)) : null;
}

/**
 * 백엔드는 모든 응답에 XSRF-TOKEN 쿠키를 내려주므로, 쿠키가 없으면(로그인 전 첫 POST)
 * GET 한 번으로 받아 둔다. 이 응답(401 등)은 쓰지 않으므로 세션 만료 처리를 타지 않는다.
 */
async function ensureCsrfToken(): Promise<string | null> {
  const existing = readCsrfToken();
  if (existing) return existing;
  await fetch(`${env.basePath}/api/me`, { credentials: "include" }).catch(() => undefined);
  return readCsrfToken();
}

/** 모든 API 호출은 이 함수를 거친다. 세션 쿠키 + 상태 변경 요청에 X-XSRF-TOKEN 헤더. */
export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? "GET").toUpperCase();
  const csrf = SAFE_METHODS.has(method) ? null : await ensureCsrfToken();

  const res = await fetch(`${env.basePath}/api${path}`, {
    ...init,
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      "X-Requested-With": "fetch",
      ...(csrf ? { [CSRF_HEADER]: csrf } : {}),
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
