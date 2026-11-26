/** 서버 오류 응답 { error: { code, message } } 를 담는 에러 */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

/** Spring이 NLP 프록시에서 만드는 오류(503 연결 안 됨, 504 응답 늦음). docs/api/04-ask-documents.md */
const NLP_ERROR_TEXT: Record<string, string> = {
  NLP_UNAVAILABLE: "물어보기 서비스에 연결할 수 없어요. 잠시 후 다시 시도해 주세요.",
  NLP_TIMEOUT: "물어보기 서비스 응답이 늦어요. 잠시 후 다시 시도해 주세요.",
};

/** 물어보기·문서 화면용. NLP 서버 문제로 실패했으면 안내 문구를, 아니면 undefined를 돌려준다 */
export function nlpErrorText(error: unknown): string | undefined {
  return error instanceof ApiError ? NLP_ERROR_TEXT[error.code] : undefined;
}
