import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import type { KnowledgeIntent, UnansweredQuestion } from '../api';
import { AskSettingsForm } from '../components/AskSettingsForm';
import { ExampleAddDialog } from '../components/ExampleAddDialog';
import { IntentAddDialog } from '../components/IntentAddDialog';
import { JobStatusNotice } from '../components/JobStatusNotice';
import { useKnowledge, useResolveQuestion, useSaveExample, useUnansweredQuestions } from '../hooks';

const text = 'font-medium text-zinc-900 dark:text-stone-50';
const sectionTitle = 'text-lg font-bold leading-7 text-neutral-700 dark:text-stone-300';
// 시안: 표 안 버튼은 줄 위에서 13px
const button = 'relative top-px rounded-lg px-3 py-1 text-lg font-bold leading-7 text-white whitespace-nowrap cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/** NLP의 사업 값: 빈 문자열이면 공통, 여러 개면 `;`로 이어 있다 */
function businessText(business: string) {
  return business === '' ? '모든 사업 공통' : business.split(';').join(', ');
}

/**
 * 물어보기 관리 (관리자, 시안 기준): 답 없음 질문 처리 + 의도·예시 질문.
 * 답 없음 질문은 고른 의도에 예시로 넣은 뒤 처리 완료한다. 등록은 반영 작업(202)이 끝나야 물어보기에 반영된다.
 */
export function AdminAskPage() {
  const knowledge = useKnowledge();
  const questions = useUnansweredQuestions();
  const saveExample = useSaveExample();
  const resolve = useResolveQuestion();
  const [picked, setPicked] = useState<Record<number, string>>({});
  const [adding, setAdding] = useState<KnowledgeIntent | null>(null);
  const [addingIntent, setAddingIntent] = useState(false);
  const [job, setJob] = useState<{ id: string; label: string } | null>(null);

  const intents = (knowledge.data?.intents ?? []).filter((i) => i.active);
  const exampleCount = (key: string) => (knowledge.data?.examples ?? []).filter((e) => e.intent_key === key && e.active).length;
  const actionError = saveExample.error ?? resolve.error;

  function handleAnswer(q: UnansweredQuestion) {
    const intentKey = picked[q.id];
    if (!intentKey) return;
    saveExample.mutate(
      { intent_key: intentKey, example: q.question },
      {
        onSuccess: (res) => {
          setJob({ id: res.job_id, label: `「${q.question}」 질문` });
          resolve.mutate(q.id);
        },
      },
    );
  }

  const questionColumns: DataTableColumn<UnansweredQuestion>[] = [
    { key: 'question', header: '질문', className: 'w-[60%] pl-[43px]', cell: (q) => <span className={`${text} break-words`}>{q.question}</span> },
    {
      key: 'intent',
      header: '의도에 예시로 추가',
      className: 'w-[29.3%] pl-0',
      cell: (q) => (
        <select
          aria-label={`${q.question} 의도 선택`}
          value={picked[q.id] ?? ''}
          onChange={(e) => setPicked((prev) => ({ ...prev, [q.id]: e.target.value }))}
          className="h-9 max-w-full rounded-sm bg-stone-200 dark:bg-zinc-700 pl-2 pr-0.5 text-lg font-medium leading-7 text-zinc-900 dark:text-stone-50 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          <option value="">의도 선택</option>
          {intents.map((i) => (
            <option key={i.intent_key} value={i.intent_key}>
              {i.name}
            </option>
          ))}
        </select>
      ),
    },
    {
      key: 'answer',
      header: <span className="sr-only">답변</span>,
      className: 'pl-0',
      cell: (q) => (
        <button type="button" disabled={!picked[q.id] || saveExample.isPending} onClick={() => handleAnswer(q)} className={`${button} bg-orange-600`}>
          답변
        </button>
      ),
    },
  ];

  const intentColumns: DataTableColumn<KnowledgeIntent>[] = [
    { key: 'name', header: '의도', className: 'w-[26.6%] pl-[43px]', cell: (i) => <span className={text}>{i.name}</span> },
    { key: 'business', header: '사업', className: 'w-[17.4%] pl-0', cell: (i) => <span className={text}>{businessText(i.business)}</span> },
    { key: 'target', header: '연결', className: 'w-[30.2%] pl-0', cell: (i) => <span className={text}>{i.target_type} · {i.target}</span> },
    { key: 'examples', header: '예시 질문', className: 'w-[15.1%] pl-0', cell: (i) => <span className={text}>{exampleCount(i.intent_key)}개</span> },
    {
      key: 'add',
      header: <span className="sr-only">예시 추가</span>,
      className: 'pl-0',
      cell: (i) => (
        <button type="button" onClick={() => setAdding(i)} className={`${button} bg-zinc-600`}>
          예시 추가
        </button>
      ),
    },
  ];

  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-stone-50">물어보기 관리</h1>
      <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-stone-300">
        등록·수정은 반영 작업이 끝나면 물어보기에 반영돼요. 답 없음 질문은 기존 의도의 예시로 넣어 처리해요.
      </p>

      <JobStatusNotice
        jobId={job?.id ?? null}
        pendingText={`${job?.label ?? ''}을(를) 반영하는 중이에요.`}
        doneText={`${job?.label ?? ''}을(를) 반영했어요.`}
        className="mt-4"
      />
      {actionError && (
        <p role="alert" className="mt-4 text-base font-medium text-red-800 dark:text-red-300">
          {nlpErrorText(actionError) ?? (actionError instanceof ApiError ? actionError.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.')}
        </p>
      )}

      <section aria-labelledby="unanswered-title" className="mt-10 flex flex-col">
        <h2 id="unanswered-title" className={sectionTitle}>
          답 없음 질문
        </h2>
        {questions.isPending ? (
          <LoadingState label="답 없음 질문을 불러오는 중" rows={2} />
        ) : questions.isError ? (
          <ErrorState title="답 없음 질문을 불러오지 못했어요." description={nlpErrorText(questions.error)} onRetry={() => void questions.refetch()} />
        ) : questions.data.questions.length === 0 ? (
          <EmptyState title="처리할 답 없음 질문이 없어요." className="py-8" />
        ) : (
          <DataTable className="table-fixed" caption="답 없음 질문" columns={questionColumns} rows={questions.data.questions} getRowKey={(q) => q.id} />
        )}
        <p className="mt-[5px] text-xs font-medium leading-4 text-neutral-700 dark:text-stone-300">질문 기록은 한 건씩만 지울 수 있고, 질문 내용은 감사 로그에 남기지 않아요.</p>
      </section>

      <section aria-labelledby="intents-title" className="mt-[52px] flex flex-col">
        <div className="flex items-end justify-between gap-4">
          <h2 id="intents-title" className={sectionTitle}>
            의도, 예시 질문
          </h2>
          {/* 시안 없음: 표 위 오른쪽에 둔 임시 버튼. 연결 대상 목록이 지식 전체에 있어 불러온 뒤에만 연다 */}
          <button type="button" disabled={!knowledge.data} onClick={() => setAddingIntent(true)} className={`${button} bg-orange-600`}>
            의도 등록
          </button>
        </div>
        {knowledge.isPending ? (
          <LoadingState label="의도를 불러오는 중" />
        ) : knowledge.isError ? (
          <ErrorState title="의도 목록을 불러오지 못했어요." description={nlpErrorText(knowledge.error)} onRetry={() => void knowledge.refetch()} />
        ) : intents.length === 0 ? (
          <EmptyState title="등록된 의도가 없어요." className="py-8" />
        ) : (
          <DataTable className="table-fixed" caption="의도와 예시 질문" columns={intentColumns} rows={intents} getRowKey={(i) => i.intent_key} />
        )}
      </section>

      <section aria-labelledby="settings-title" className="mt-[52px] flex flex-col">
        <h2 id="settings-title" className={sectionTitle}>
          기준값
        </h2>
        <p className="text-xs font-medium leading-4 text-neutral-700 dark:text-stone-300">답변·후보·답 없음을 가르는 점수예요. 모든 사업에 함께 적용돼요.</p>
        {knowledge.isPending ? (
          <LoadingState label="기준값을 불러오는 중" rows={2} />
        ) : knowledge.isError ? (
          <ErrorState title="기준값을 불러오지 못했어요." description={nlpErrorText(knowledge.error)} onRetry={() => void knowledge.refetch()} />
        ) : (
          // 반영이 끝나 지식을 다시 불러오면 새 값으로 다시 그린다
          <AskSettingsForm
            key={knowledge.dataUpdatedAt}
            settings={knowledge.data.settings}
            onStarted={(id) => setJob({ id, label: '기준값' })}
            className="mt-3"
          />
        )}
      </section>

      <IntentAddDialog
        knowledge={addingIntent ? (knowledge.data ?? null) : null}
        onClose={() => setAddingIntent(false)}
        onStarted={(id, name) => {
          setAddingIntent(false);
          setJob({ id, label: `의도 「${name}」` });
        }}
      />
      <ExampleAddDialog
        intent={adding}
        onClose={() => setAdding(null)}
        onStarted={(id, example) => {
          setAdding(null);
          setJob({ id, label: `예시 「${example}」` });
        }}
      />
    </div>
  );
}
