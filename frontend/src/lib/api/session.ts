/**
 * fetch 래퍼(client.ts)는 app 계층(라우터)을 직접 참조할 수 없으므로,
 * app이 라우터 준비 후 핸들러를 등록해 두고 client.ts가 그걸 호출한다.
 */
type SessionExpiredHandler = () => void;

let handler: SessionExpiredHandler | null = null;

export function setSessionExpiredHandler(fn: SessionExpiredHandler) {
  handler = fn;
}

export function notifySessionExpired() {
  handler?.();
}
