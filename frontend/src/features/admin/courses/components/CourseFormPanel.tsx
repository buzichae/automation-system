import { X } from 'lucide-react';
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useAreas, useBusinesses, useOrgUnits } from '@/features/admin/master';
import { useUsers } from '@/features/admin/users';
import { ApiError } from '@/lib/api/errors';
import { DATE_INPUT_MAX, isValidDate } from '@/lib/date';
import { cn } from '@/lib/utils';
import type { Course } from '@/types/api';
import type { AssigneeEmails, ReschedulePreview } from '../api';
import { useCreateCourse, useReschedulePreview, useUpdateCourse } from '../hooks';

/** create: 과정 등록(전체) · assign: 영역별 담당자만 · schedule: 시작일·종료일만(미리보기 포함) */
export type CourseFormMode = 'create' | 'assign' | 'schedule';

type CourseFormPanelProps = {
  /** null이면 닫힘 */
  mode: CourseFormMode | null;
  /** assign·schedule에서 고칠 과정 */
  course: Course | null;
  /** 등록 기본 사업 (상단에서 고른 사업) */
  defaultBusiness: string | null;
  onDone: (message: string) => void;
  onClose: () => void;
};

const label = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-greyscale-400';
const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600';
/** 시안: 한 줄 칸은 384px(w-96), 두 칸 줄은 208px(w-52)씩 사이 28px. 스크롤바가 생기면 두 칸은 같이 줄어든다 */
const single = 'w-96 max-w-full';
const half = 'w-52 min-w-0 shrink';
const button = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

function Field({ id, title, children, className }: { id: string; title: string; children: ReactNode; className?: string }) {
  return (
    <div className={cn('flex flex-col gap-1', className)}>
      <label htmlFor={id} className={label}>
        {title}
      </label>
      {children}
    </div>
  );
}

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '저장하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
}

/**
 * 과정 등록·담당자 변경·일정 변경 패널 (시안: 과정 등록 팝업, 할 일 상세 패널과 같은 502px 오른쪽 모달).
 * 담당자 변경·일정 변경은 시안이 없어 같은 패널에서 해당 항목만 보인다.
 */
export function CourseFormPanel({ mode, course, defaultBusiness, onDone, onClose }: CourseFormPanelProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (mode && !dialog.open) dialog.showModal();
    if (!mode && dialog.open) dialog.close();
  }, [mode]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="course-form-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => e.target === e.currentTarget && onClose()}
      className="my-auto ml-auto mr-4 md:mr-[44px] h-[995px] max-h-[calc(100vh-2rem)] w-[502px] max-w-[calc(100vw-2rem)] overflow-hidden rounded-xl bg-white dark:bg-brand-dark-card text-zinc-900 dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-transparent backdrop:backdrop-blur-[2px]"
    >
      {mode && (
        <FormBody key={`${mode}-${course?.id ?? 'new'}`} mode={mode} course={course} defaultBusiness={defaultBusiness} onDone={onDone} onClose={onClose} />
      )}
    </dialog>
  );
}

function FormBody({ mode, course, defaultBusiness, onDone, onClose }: CourseFormPanelProps & { mode: CourseFormMode }) {
  const businesses = useBusinesses();
  const orgUnits = useOrgUnits();
  const areas = useAreas();
  const users = useUsers({ status: 'ACTIVE', size: 100 });
  const create = useCreateCourse();
  const update = useUpdateCourse();
  const preview = useReschedulePreview();

  const businessOptions = (businesses.data?.items ?? []).filter((b) => b.active).map((b) => b.name);
  const orgOptions = (orgUnits.data?.items ?? []).filter((o) => o.active).map((o) => o.name);
  const areaNames = (areas.data?.items ?? []).filter((a) => a.active).sort((a, b) => a.order - b.order).map((a) => a.name);
  const assigneeOptions = (users.data?.items ?? []).filter((u) => u.roles.some((r) => r.role === 'ASSIGNEE'));

  const [externalKey, setExternalKey] = useState('');
  const [business, setBusiness] = useState(defaultBusiness ?? '');
  const [name, setName] = useState('');
  const [startDate, setStartDate] = useState(course?.startDate ?? '');
  const [endDate, setEndDate] = useState(course?.endDate ?? '');
  const [capacity, setCapacity] = useState('30');
  const [orgUnit, setOrgUnit] = useState('');
  const [assignees, setAssignees] = useState<AssigneeEmails>(() =>
    Object.fromEntries(Object.entries(course?.assignees ?? {}).map(([area, list]) => [area, list.map((a) => a.email)])),
  );
  const [localError, setLocalError] = useState<string | null>(null);

  const chosenBusiness = businessOptions.includes(business) ? business : (businessOptions[0] ?? '');
  const chosenOrg = orgOptions.includes(orgUnit) ? orgUnit : (orgOptions[0] ?? '');
  const pending = create.isPending || update.isPending;
  const serverError = create.error ?? update.error;
  /** 두 날짜가 모두 바른 형식이고 종료일이 시작일보다 빠르지 않은지 */
  const datesReady = isValidDate(startDate) && isValidDate(endDate) && endDate >= startDate;

  /** 날짜를 바꾼다. 일정 변경이면 두 날짜가 바르고 원래와 다를 때 영향 건수를 미리 받는다 */
  function changeDates(nextStart: string, nextEnd: string) {
    setStartDate(nextStart);
    setEndDate(nextEnd);
    if (mode !== 'schedule' || !course || !isValidDate(nextStart) || !isValidDate(nextEnd) || nextEnd < nextStart) return;
    if (nextStart === course.startDate && nextEnd === course.endDate) return;
    preview.mutate({ id: course.id, startDate: nextStart, endDate: nextEnd });
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (mode !== 'assign' && (!startDate || !endDate)) return setLocalError('시작일과 종료일을 입력해 주세요.');
    if (mode !== 'assign' && (!isValidDate(startDate) || !isValidDate(endDate))) return setLocalError('날짜를 바르게 입력해 주세요. 연도는 4자리예요.');
    if (mode !== 'assign' && endDate < startDate) return setLocalError('종료일이 시작일보다 빨라요.');

    if (mode === 'create') {
      if (!externalKey.trim() || !name.trim()) return setLocalError('외부키와 과정명을 입력해 주세요.');
      const cap = Number(capacity);
      if (!Number.isInteger(cap) || cap < 0) return setLocalError('정원은 0 이상의 숫자로 입력해 주세요.');
      create.mutate(
        { externalKey: externalKey.trim(), business: chosenBusiness, name: name.trim(), startDate, endDate, capacity: cap, orgUnit: chosenOrg, assignees },
        { onSuccess: (res) => onDone(`과정을 등록했어요. 할 일 ${res.createdTasks}건이 자동 생성됐어요.`) },
      );
      return;
    }
    if (!course) return;
    if (mode === 'assign') {
      update.mutate({ id: course.id, patch: { assignees } }, { onSuccess: () => onDone(`${course.externalKey} 과정의 담당자를 바꿨어요.`) });
      return;
    }
    update.mutate(
      { id: course.id, patch: { startDate, endDate } },
      {
        onSuccess: (res) =>
          onDone(
            `${course.externalKey} 과정 일정을 바꿨어요. 미완료 ${res.recalculatedCount}건 재계산 · 완료 ${res.keptDoneCount}건 유지 · 확인 필요 ${res.needsAttentionCount}건`,
          ),
      },
    );
  }

  const title = mode === 'create' ? '과정 등록' : `${course?.name ?? ''} · ${mode === 'assign' ? '담당자 변경' : '일정 변경'}`;

  return (
    <form onSubmit={handleSubmit} noValidate className="relative flex h-full flex-col px-[27px] pb-5 pt-16">
      <button type="button" onClick={onClose} aria-label="닫기" className="absolute right-[11px] top-[11px] flex size-6 items-center justify-center rounded-sm cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600">
        <X aria-hidden="true" className="size-4" />
      </button>
      <h2 id="course-form-title" className="text-lg font-bold leading-7">
        {title}
      </h2>

      <div className="mt-[26px] flex flex-1 flex-col gap-[18px] overflow-y-auto pb-4">
        {mode === 'create' && (
          <>
            <Field id="course-key" title="외부키" className={single}>
              <input id="course-key" value={externalKey} onChange={(e) => setExternalKey(e.target.value)} maxLength={50} placeholder="C-0030~1" className={cn(field, 'placeholder:text-stone-400')} />
            </Field>
            <Field id="course-business" title="사업" className={single}>
              <select id="course-business" value={chosenBusiness} onChange={(e) => setBusiness(e.target.value)} className={cn(field, 'cursor-pointer')}>
                {businessOptions.map((b) => (
                  <option key={b} value={b}>
                    {b}
                  </option>
                ))}
              </select>
            </Field>
            <Field id="course-name" title="과정명" className={single}>
              <input id="course-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={200} className={field} />
            </Field>
          </>
        )}

        {mode !== 'assign' && (
          <div className="flex gap-7">
            <Field id="course-start" title="시작일" className={half}>
              <input id="course-start" type="date" max={DATE_INPUT_MAX} value={startDate} onChange={(e) => changeDates(e.target.value, endDate)} className={field} />
            </Field>
            <Field id="course-end" title="종료일" className={half}>
              <input
                id="course-end"
                type="date"
                min={isValidDate(startDate) ? startDate : undefined}
                max={DATE_INPUT_MAX}
                value={endDate}
                onChange={(e) => changeDates(startDate, e.target.value)}
                className={field}
              />
            </Field>
          </div>
        )}

        {mode === 'schedule' && course && (
          <SchedulePreview
            data={preview.data}
            pending={preview.isPending}
            error={preview.error}
            ready={datesReady}
            unchanged={startDate === course.startDate && endDate === course.endDate}
          />
        )}

        {mode === 'create' && (
          <div className="flex gap-7">
            <Field id="course-capacity" title="정원" className={half}>
              <input id="course-capacity" type="number" min={0} value={capacity} onChange={(e) => setCapacity(e.target.value)} className={field} />
            </Field>
            <Field id="course-org" title="조직 단위" className={half}>
              <select id="course-org" value={chosenOrg} onChange={(e) => setOrgUnit(e.target.value)} className={cn(field, 'cursor-pointer')}>
                {orgOptions.map((o) => (
                  <option key={o} value={o}>
                    {o}
                  </option>
                ))}
              </select>
            </Field>
          </div>
        )}

        {mode !== 'schedule' &&
          areaNames.map((area, i) => (
            <Field key={area} id={`course-area-${i}`} title={`${area} 담당자`} className={cn(single, i > 0 && 'mt-1.5')}>
              <select
                id={`course-area-${i}`}
                multiple
                value={assignees[area] ?? []}
                onChange={(e) => {
                  const picked = [...e.target.selectedOptions].map((o) => o.value);
                  // 「없음」을 고르면 그 영역을 미배정으로 둔다
                  setAssignees((prev) => ({ ...prev, [area]: picked.includes('') ? [] : picked }));
                }}
                className={cn(field, 'h-24 py-1.5')}
              >
                <option value="">없음</option>
                {assigneeOptions.map((u) => (
                  <option key={u.email} value={u.email}>
                    {u.name} ({u.email.split('@')[0]})
                  </option>
                ))}
              </select>
            </Field>
          ))}
      </div>

      {(localError || serverError) && (
        <p role="alert" className="mb-2 text-xs font-medium text-red-800 dark:text-red-300">
          {localError ?? errorText(serverError)}
        </p>
      )}
      <div className="flex justify-end gap-[9px] pr-0.5">
        <button type="button" onClick={onClose} className={cn(button, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600')}>
          취소
        </button>
        <button type="submit" disabled={pending} className={cn(button, 'bg-orange-600 text-white')}>
          저장
        </button>
      </div>
    </form>
  );
}

function SchedulePreview({
  data,
  pending,
  error,
  ready,
  unchanged,
}: {
  data: ReschedulePreview | undefined;
  pending: boolean;
  error: unknown;
  /** false면 날짜가 틀려 미리보기를 받지 않았으므로, 이전 결과를 보이지 않는다 */
  ready: boolean;
  unchanged: boolean;
}) {
  const box = 'rounded-sm bg-slate-50 dark:bg-greyscale-800 px-3 py-2 text-xs font-medium leading-5 text-zinc-600 dark:text-greyscale-300';
  if (unchanged) return <p className={box}>날짜를 바꾸면 영향받는 할 일이 미리 계산돼요.</p>;
  if (!ready) return <p className={box}>시작일과 종료일을 바르게 입력하면 영향받는 할 일이 계산돼요.</p>;
  if (pending) return <p className={box}>영향을 계산하는 중…</p>;
  if (error) return <p className={cn(box, 'text-red-800 dark:text-red-300')}>{errorText(error)}</p>;
  if (!data) return null;
  return (
    <p className={box}>
      <b className="text-zinc-900 dark:text-greyscale-50">미리보기</b> · 미완료 재계산 {data.recalculatedCount}건 · 완료 유지 {data.keptDoneCount}건 · 확인 필요 {data.needsAttentionCount}건
    </p>
  );
}
