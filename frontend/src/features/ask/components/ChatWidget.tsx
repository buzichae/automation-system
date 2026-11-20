import { SendHorizontal, X } from 'lucide-react';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { documentFileUrl } from '@/features/documents';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import { useUrlParam } from '@/lib/url-state';
import { useBusinessStore } from '@/stores/business';
import type { AskResult } from '../api';
import { useAskQuestion, useReportNoAnswer, useSelectCandidate } from '../hooks';

type NewMessage =
  | { role: 'user'; text: string }
  | { role: 'bot'; result: AskResult }
  | { role: 'error'; text: string };

type ChatMessage = NewMessage & { id: number };

const MAX_LENGTH = 2000;

function errorText(error: unknown) {
  return nlpErrorText(error) ?? (error instanceof ApiError ? error.message : '답을 받지 못했어요. 잠시 뒤 다시 시도해 주세요.');
}

const bubble = 'max-w-[85%] rounded-[32px] px-4 py-1.5 text-base font-medium leading-6 whitespace-pre-line break-words';

/**
 * 오른쪽 아래 챗봇 버튼 + 열면 뜨는 챗봇 패널 (시안 기준). 열림 상태는 주소 쿼리 `?ask=open`.
 * 대화 내용은 화면 상태라 이 컴포넌트가 들고 있고, 레이아웃에 늘 붙어 있어 화면을 옮겨도 남는다.
 */
export function ChatWidget() {
  const [ask, setAsk] = useUrlParam('ask');
  const open = ask === 'open';
  const business = useBusinessStore((s) => s.business);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [draft, setDraft] = useState('');
  const nextId = useRef(1);
  const listRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const askQuestion = useAskQuestion();
  const selectCandidate = useSelectCandidate();
  const reportNoAnswer = useReportNoAnswer();
  /** 「원하는 답이 아니에요」를 보낸 질문 기록 번호 */
  const [reported, setReported] = useState<ReadonlySet<number>>(new Set());
  const pending = askQuestion.isPending || selectCandidate.isPending;

  function push(message: NewMessage) {
    const id = nextId.current++;
    setMessages((prev) => [...prev, { ...message, id }]);
  }

  // 새 말풍선이 생기면 맨 아래로 내린다
  useEffect(() => {
    listRef.current?.scrollTo({ top: listRef.current.scrollHeight });
  }, [messages, pending]);

  useEffect(() => {
    if (open) inputRef.current?.focus();
  }, [open]);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const question = draft.trim();
    if (!question || !business || pending) return;
    push({ role: 'user', text: question });
    setDraft('');
    askQuestion.mutate(
      { question, business },
      {
        onSuccess: (result) => push({ role: 'bot', result }),
        onError: (error) => push({ role: 'error', text: errorText(error) }),
      },
    );
  }

  function handleSelect(logId: number, label: string, intentKey: string, qaKey?: string | null) {
    push({ role: 'user', text: label });
    selectCandidate.mutate(
      { logId, intent_key: intentKey, qa_key: qaKey },
      {
        onSuccess: (result) => push({ role: 'bot', result }),
        onError: (error) => push({ role: 'error', text: errorText(error) }),
      },
    );
  }

  function handleReport(logId: number) {
    reportNoAnswer.mutate(logId, {
      onSuccess: () => setReported((prev) => new Set(prev).add(logId)),
      onError: (error) => push({ role: 'error', text: errorText(error) }),
    });
  }

  if (!open) {
    return (
      <button
        type="button"
        onClick={() => setAsk('open')}
        aria-label="챗봇 열기"
        aria-expanded={false}
        className="fixed bottom-[33px] right-[48px] z-30 size-14 rounded-3xl bg-gradient-to-b from-orange-600 to-orange-400 cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
      />
    );
  }

  return (
    <section
      role="dialog"
      aria-label="챗봇"
      className="fixed bottom-[29px] right-[44px] z-30 flex h-[590px] max-h-[calc(100vh-2rem)] w-[463px] max-w-[calc(100vw-2rem)] flex-col overflow-hidden rounded-xl bg-slate-100 dark:bg-zinc-800 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)]"
    >
      <button
        type="button"
        onClick={() => setAsk(null)}
        aria-label="챗봇 닫기"
        className="absolute right-[11px] top-[11px] flex size-6 items-center justify-center rounded-sm text-zinc-900 dark:text-stone-50 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
      >
        <X aria-hidden="true" className="size-4" />
      </button>

      {/* 시안: 인사말 아래 25px부터 말풍선, 말풍선 사이 32px, 내 말풍선 오른쪽 끝은 패널 끝에서 35px.
          스크롤바 자리를 늘 비워 두어(scrollbar-gutter) 말풍선이 늘어도 위치가 바뀌지 않게 한다 */}
      <div ref={listRef} aria-live="polite" className="flex flex-1 flex-col overflow-y-auto [scrollbar-gutter:stable] pb-4 pl-[15px] pr-[18px] pt-[105px]">
        <div className="pl-[18px] text-zinc-900 dark:text-stone-50">
          <p className="text-3xl font-bold leading-10">
            안녕하세요.
            <br />
            챗봇 상담서비스 입니다.
          </p>
          <p className="text-base font-medium leading-6">등록된 Q&amp;A와 문서에서만 답합니다.</p>
        </div>

        <div className="mt-[25px] flex flex-col gap-8 empty:hidden">
          {messages.map((m) =>
            m.role === 'user' ? (
              <p key={m.id} className={`${bubble} self-end bg-orange-600 text-slate-50`}>
                {m.text}
              </p>
            ) : m.role === 'error' ? (
              <p key={m.id} role="alert" className={`${bubble} self-start bg-gray-300 dark:bg-zinc-600 text-red-800 dark:text-red-300`}>
                {m.text}
              </p>
            ) : (
              <BotAnswer
                key={m.id}
                result={m.result}
                business={business ?? ''}
                disabled={pending}
                onSelect={handleSelect}
                report={m.result.log_id === null ? null : reported.has(m.result.log_id) ? 'done' : reportNoAnswer.isPending && reportNoAnswer.variables === m.result.log_id ? 'pending' : 'idle'}
                onReport={handleReport}
              />
            ),
          )}

          {pending && <p className={`${bubble} self-start bg-gray-300 dark:bg-zinc-600 text-zinc-900 dark:text-stone-50`}>작성 중...</p>}
        </div>
      </div>

      {/* 시안: 입력 칸 384px, 보내기 버튼은 오른쪽 끝에서 9px */}
      <form onSubmit={handleSubmit} className="flex h-[74px] shrink-0 items-center gap-[11px] border-t border-gray-200 dark:border-zinc-700 bg-white dark:bg-zinc-900 pl-[15px] pr-[9px]">
        <label htmlFor="chat-question" className="sr-only">
          질문
        </label>
        <input
          id="chat-question"
          ref={inputRef}
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          maxLength={MAX_LENGTH}
          disabled={!business}
          placeholder={business ? undefined : '위에서 사업을 고르면 질문할 수 있어요.'}
          autoComplete="off"
          className="h-12 min-w-0 flex-1 rounded-[32px] bg-gray-200 dark:bg-zinc-700 px-5 text-base font-medium leading-6 text-black dark:text-stone-50 placeholder:text-stone-500 disabled:cursor-not-allowed focus-visible:outline-2 focus-visible:outline-orange-600"
        />
        <button
          type="submit"
          aria-label="보내기"
          disabled={!business || pending || draft.trim() === ''}
          className="flex size-11 shrink-0 items-center justify-center rounded-full bg-orange-600 text-slate-50 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          <SendHorizontal aria-hidden="true" className="size-5" />
        </button>
      </form>
    </section>
  );
}

type BotAnswerProps = {
  result: AskResult;
  business: string;
  disabled: boolean;
  onSelect: (logId: number, label: string, intentKey: string, qaKey?: string | null) => void;
  /** 「원하는 답이 아니에요」 상태. 질문 기록이 없으면(개인정보 경고) null */
  report: 'idle' | 'pending' | 'done' | null;
  onReport: (logId: number) => void;
};

/** 답 한 건. 시안에는 글자 답만 있어, 근거 문서·후보·화면 안내는 말풍선 아래 작은 링크·버튼으로 붙였다 */
function BotAnswer({ result, business, disabled, onSelect, report, onReport }: BotAnswerProps) {
  const text = result.kind === 'answer' ? result.answer.text : result.message;
  const link = 'text-sm font-medium leading-5 text-orange-600 underline underline-offset-2 focus-visible:outline-2 focus-visible:outline-orange-600';

  return (
    <div className="flex max-w-[85%] flex-col items-start gap-1.5 self-start">
      <p className={`${bubble} max-w-full bg-gray-300 dark:bg-zinc-600 text-zinc-900 dark:text-stone-50`}>{text}</p>

      {result.kind === 'answer' && result.answer.sources.length > 0 && (
        <ul className="flex flex-col gap-0.5 pl-4">
          {result.answer.sources.map((s) => (
            <li key={`${s.document_id}-${s.page}`}>
              <a href={documentFileUrl(s.document_id, business, s.page)} target="_blank" rel="noreferrer" className={link}>
                {s.title} ({s.page}쪽)
              </a>
            </li>
          ))}
        </ul>
      )}

      {result.kind === 'candidates' && result.log_id !== null && (
        <div className="flex flex-wrap gap-1.5 pl-4">
          {result.candidates.map((c) => (
            <button
              key={c.intent_key}
              type="button"
              disabled={disabled}
              onClick={() => onSelect(result.log_id as number, c.label, c.intent_key, c.qa_key)}
              className="rounded-[32px] border border-orange-600 bg-white dark:bg-zinc-900 px-3 py-1 text-sm font-medium leading-5 text-orange-600 cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600"
            >
              {c.label}
            </button>
          ))}
        </div>
      )}

      {result.kind === 'screen' && result.screen.available && result.screen.path && (
        <Link to={result.screen.path} className={`${link} pl-4`}>
          {result.screen.label}
        </Link>
      )}

      {/* 받은 답(답변·화면 안내)이 원하는 답이 아니면 관리자의 답 없음 질문 목록에 올린다 (시안 없음) */}
      {(result.kind === 'answer' || result.kind === 'screen') && result.log_id !== null && report !== null && (
        report === 'done' ? (
          <p className="pl-4 text-xs font-medium leading-4 text-zinc-600 dark:text-stone-400">알려 주셔서 고마워요. 관리자가 확인할게요.</p>
        ) : (
          <button
            type="button"
            disabled={report === 'pending'}
            onClick={() => onReport(result.log_id as number)}
            className="ml-4 text-xs font-medium leading-4 text-zinc-600 dark:text-stone-400 underline underline-offset-2 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600"
          >
            원하는 답이 아니에요
          </button>
        )
      )}
    </div>
  );
}
