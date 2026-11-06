/** 환경변수는 이 파일에서만 읽는다. */
export const env = {
  /** 앱이 붙는 경로 (예: /portal). 비어 있으면 루트 */
  basePath: (import.meta.env.VITE_BASE_PATH as string | undefined) ?? "",
  /** 개발 중 MSW 사용 여부 */
  useMock: import.meta.env.VITE_USE_MOCK === "true",
};
