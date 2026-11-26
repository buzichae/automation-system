import { QueryClient } from "@tanstack/react-query";
import { ApiError, nlpErrorText } from "./api/errors";

/** TanStack Query 기본 재시도 횟수 */
const MAX_RETRIES = 3;

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // 다시 시도해도 결과가 같은 오류는 곧바로 안내한다. 오류 화면의 「다시 시도」 버튼으로 사용자가 다시 부를 수 있다.
      // - 4xx(권한 없음·없는 자료·잘못된 요청): 같은 요청은 같은 답이 온다
      // - NLP가 꺼졌거나(503) 늦음(504): 곧바로 나아지지 않는다
      // 네트워크 오류와 그 밖의 5xx만 MAX_RETRIES번까지 다시 시도한다.
      retry: (failureCount, error) => {
        if (error instanceof ApiError && error.status >= 400 && error.status < 500) return false;
        return nlpErrorText(error) === undefined && failureCount < MAX_RETRIES;
      },
    },
  },
});
