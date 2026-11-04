export type Role = 'member' | 'leader' | 'admin'
export interface User { id: string; name: string; email?: string; role: Role; status: 'pending' | 'approved'; businesses: string[]; allowed_doc_ids?: string[] | null; allowed_intent_keys?: string[] | null }
export interface Session { authenticated: boolean; auth_mode: 'google' | 'development'; google_configured: boolean; google_login_url: string; user: User | null; csrf_token?: string; nlp: { ready: boolean; updating: boolean }; notice?: string }
export interface DocumentRow { id: string; title: string; business: string; page_count: number; status: string; active?: boolean }
export interface Source { document_id: string; title: string; page: number; quote?: string }
export interface AskResult { kind: string; message?: string; log_id?: number | null; elapsed_ms?: number; revision?: number; answer?: { mode: string; title: string; text: string; sources?: Source[] }; candidates?: { label: string; intent_key: string; qa_key?: string }[]; trace?: { title: string; detail: string }[]; screen?: { available: boolean; path: string; label: string } }
export interface QA { qa_key: string; business: string; question: string; answer: string; source_doc_id: string; source_page: number; active: boolean }
export interface Intent { intent_key: string; name: string; business: string; target_type: 'QA' | 'DOC' | 'SCREEN'; target: string; qa_keys?: string[]; active: boolean }
export interface Example { id: string; intent_key: string; example: string; active: boolean }
export interface Knowledge { revision: number; qa: QA[]; intents: Intent[]; examples: Example[]; documents: DocumentRow[]; settings: Record<string, number> & { screen_routes?: Record<string, unknown> } }
export interface InboxRow { id: number; business: string; question: string; created_at: string; reported_no_answer: boolean; resolved: boolean }
export interface RequestOptions { method?: 'GET' | 'POST' | 'PATCH'; body?: unknown; signal?: AbortSignal; accepted?: number }
export type Api = <T>(url: string, options?: RequestOptions) => Promise<T>
export class ApiError extends Error { status: number; constructor(message: string, status: number) { super(message); this.status = status } }
export const roleNames: Record<Role, string> = { member: '구성원', leader: '리더', admin: '관리자' }
export const messageOf = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했습니다.'
export const isAbort = (error: unknown) => error instanceof Error && error.name === 'AbortError'
export const query = (business: string) => '?business=' + encodeURIComponent(business)
export const pdfURL = (id: string, business: string, page = 1) => '/api/nlp/documents/' + encodeURIComponent(id) + '/file' + query(business) + '#page=' + Math.max(1, page)
export function client(csrf: string | undefined, controller: AbortController, denied: () => void): Api {
  return async <T,>(url: string, options: RequestOptions = {}): Promise<T> => {
    const headers: Record<string, string> = { Accept: 'application/json' }
    const method = options.method || 'GET'
    let body: BodyInit | undefined
    if (method !== 'GET') { if (!csrf) throw new Error('보안 세션을 확인하지 못했습니다. 세션을 새로 확인해주세요.'); headers['X-CSRF-Token'] = csrf }
    if (options.body instanceof FormData) body = options.body
    else if (options.body !== undefined) { body = JSON.stringify(options.body); headers['Content-Type'] = 'application/json' }
    const signal = options.signal ? AbortSignal.any([controller.signal, options.signal]) : controller.signal
    const response = await fetch(url, { method, body, headers, credentials: 'same-origin', cache: 'no-store', signal })
    let data
    try { data = await response.json() } catch { throw new Error('JSON 응답을 받지 못했습니다. 백엔드 연결을 확인해주세요.') }
    if (signal.aborted) throw new DOMException('취소된 요청', 'AbortError')
    if (!response.ok) { if (response.status === 401 || response.status === 403) denied(); throw new ApiError(data.error?.message || (typeof data.detail === 'string' ? data.detail : '요청 권한과 입력 내용을 확인해주세요.'), response.status) }
    if (options.accepted && response.status !== options.accepted) throw new Error('작업 접수를 확인하지 못했습니다. 상태를 새로 확인해주세요.')
    return data as T
  }
}
