import { useCallback } from 'react';
import { useSearchParams } from 'react-router';

/**
 * 주소 쿼리(`?key=value`) 한 칸을 상태처럼 읽고 쓴다. 필터·탭·패널 상태를 주소에 저장하는 규칙용.
 * 값을 null이나 빈 문자열로 바꾸면 쿼리에서 지운다. 뒤로 가기 기록은 쌓지 않는다(replace).
 */
export function useUrlParam(key: string) {
  const [params, setParams] = useSearchParams();
  const value = params.get(key);

  const setValue = useCallback(
    (next: string | null) => {
      setParams(
        (prev) => {
          const copy = new URLSearchParams(prev);
          if (next === null || next === '') copy.delete(key);
          else copy.set(key, next);
          return copy;
        },
        { replace: true },
      );
    },
    [key, setParams],
  );

  return [value, setValue] as const;
}
