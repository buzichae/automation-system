import { QueryClient } from "@tanstack/react-query";
import { nlpErrorText } from "./api/errors";

/** TanStack Query 기본 재시도 횟수 */
const MAX_RETRIES = 3;

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // NLP가 꺼졌거나(503) 늦으면(504) 곧바로 나아지지 않으므로 다시 시도하지 않고 바로 안내한다.
      // 오류 화면의 「다시 시도」 버튼으로 사용자가 다시 부를 수 있다.
      retry: (failureCount, error) => nlpErrorText(error) === undefined && failureCount < MAX_RETRIES,
    },
  },
});
