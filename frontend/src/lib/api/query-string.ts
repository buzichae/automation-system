type QueryValue = string | number | boolean | null | undefined | readonly (string | number)[];

/**
 * 객체를 `?a=1&b=2` 형태로 바꾼다. undefined·null·빈 문자열·빈 배열은 뺀다.
 * 배열은 쉼표로 이어 한 값으로 보낸다 (예: status=OVERDUE,DUE_SOON).
 */
export function toQueryString(query: Record<string, QueryValue>): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === null || value === '') continue;
    if (Array.isArray(value)) {
      if (value.length > 0) params.set(key, value.join(','));
    } else {
      params.set(key, String(value));
    }
  }
  const text = params.toString();
  return text ? `?${text}` : '';
}
