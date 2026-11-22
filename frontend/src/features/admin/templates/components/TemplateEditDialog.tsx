import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { ApiError } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import type { Template, TemplateAffected } from '../api';
import { useUpdateTemplate } from '../hooks';

type TemplateEditDialogProps = {
  /** null이면 닫힘 */
  template: Template | null;
  onDone: (template: Template, affected: TemplateAffected) => void;
  onClose: () => void;
};

const label = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-greyscale-400';
const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 outline outline-1 -outline-offset-1 outline-gray-400 disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600';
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

/** 빈 칸은 null(값 지움), 숫자가 아니면 undefined(잘못된 입력) */
function parseOffset(value: string): number | null | undefined {
  if (value.trim() === '') return null;
  return /^-?\d+$/.test(value.trim()) ? Number(value) : undefined;
}

const toText = (n: number | null | undefined) => (n == null ? '' : String(n));

/**
 * 템플릿 수정 팝업 (시안 기준): 오프셋(기본·장기·단기)과 리더 확인 필요만 고친다.
 * 상시 업무는 마감이 없어 오프셋·리더 확인을 쓸 수 없다.
 * 왼쪽 아래 「사용 안 함 / 다시 사용」은 시안에 없어 임시로 더했다. 영향이 커서 한 번 더 확인한 뒤 바꾼다.
 */
export function TemplateEditDialog({ template, onDone, onClose }: TemplateEditDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (template && !dialog.open) dialog.showModal();
    if (!template && dialog.open) dialog.close();
  }, [template]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="template-edit-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-brand-dark-card text-black dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {template && <EditForm key={template.id} template={template} onDone={onDone} onClose={onClose} />}
    </dialog>
  );
}

function EditForm({ template, onDone, onClose }: { template: Template } & Omit<TemplateEditDialogProps, 'template'>) {
  const update = useUpdateTemplate();
  const always = template.baseDate === 'ALWAYS';
  const [base, setBase] = useState(toText(template.offsets?.default));
  const [long, setLong] = useState(toText(template.offsets?.long));
  const [short, setShort] = useState(toText(template.offsets?.short));
  const [needsReview, setNeedsReview] = useState(template.needsReview);
  const [localError, setLocalError] = useState<string | null>(null);
  /** 「사용 안 함 / 다시 사용」을 한 번 눌러 확인을 기다리는 중 */
  const [confirmingActive, setConfirmingActive] = useState(false);

  /** 템플릿은 지울 수 없어 사용 여부로만 정리한다. 서버가 할 일을 정리·다시 만든다 (05-admin-courses.md PATCH) */
  function toggleActive() {
    setLocalError(null);
    update.mutate({ id: template.id, patch: { active: !template.active } }, { onSuccess: (res) => onDone(res, res.affected) });
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (always) {
      onClose();
      return;
    }
    const offsets = { default: parseOffset(base), long: parseOffset(long), short: parseOffset(short) };
    if (Object.values(offsets).some((v) => v === undefined)) return setLocalError('오프셋은 정수(일)로 입력해 주세요. 비우면 기본값을 써요.');
    update.mutate(
      { id: template.id, patch: { offsets: offsets as { default: number | null; long: number | null; short: number | null }, needsReview } },
      { onSuccess: (res) => onDone(res, res.affected) },
    );
  }

  const error = localError ?? (update.error ? (update.error instanceof ApiError ? update.error.message : '저장하지 못했어요. 잠시 뒤 다시 시도해 주세요.') : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col px-[34px] pb-[30px] pt-[27px]">
      <h2 id="template-edit-title" className="text-lg font-bold leading-7">
        템플릿 수정, {template.name}
      </h2>

      {/* 시안: 오프셋 두 칸은 208px(w-52)씩, 단기 칸은 384px(w-96), 체크박스 줄은 단기 칸 아래 4px, 버튼은 그 아래 22px */}
      <div className="mt-[11px] flex gap-3">
        <Field id="tpl-default" title="기본 오프셋" className="w-52 shrink-0">
          <input id="tpl-default" inputMode="numeric" value={base} onChange={(e) => setBase(e.target.value)} disabled={always} className={field} />
        </Field>
        <Field id="tpl-long" title="장기" className="w-52 shrink-0">
          <input id="tpl-long" inputMode="numeric" value={long} onChange={(e) => setLong(e.target.value)} disabled={always} className={field} />
        </Field>
      </div>
      <Field id="tpl-short" title="단기" className="mt-2.5 w-96 max-w-full">
        <input id="tpl-short" inputMode="numeric" value={short} onChange={(e) => setShort(e.target.value)} disabled={always} className={field} />
      </Field>

      <label className="mt-1 inline-flex items-center gap-[3px] self-start text-[10px] font-medium leading-3 cursor-pointer has-disabled:cursor-not-allowed has-disabled:opacity-50">
        <input type="checkbox" checked={needsReview} onChange={(e) => setNeedsReview(e.target.checked)} disabled={always} className="size-3 accent-gray-400 cursor-pointer" />
        리더 확인 필요{always && ' (상시 업무는 쓸 수 없어요)'}
      </label>

      {error && (
        <p role="alert" className="mt-3 text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      {confirmingActive ? (
        <div role="group" aria-labelledby="template-active-confirm" className="mt-[22px] flex flex-col gap-2 rounded-sm bg-white dark:bg-greyscale-800 px-3 py-2.5 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600">
          <p id="template-active-confirm" className="text-xs font-medium leading-5">
            {template.active
              ? '사용 안 함으로 바꾸면 이 항목의 미완료 할 일이 모든 과정에서 빠지고, 이미 완료한 할 일은 「확인 필요」로 표시돼요.'
              : '다시 사용하면 끝나지 않은 과정에 이 항목의 할 일이 다시 생겨요.'}
          </p>
          <div className="flex justify-end gap-[9px]">
            <button type="button" onClick={() => setConfirmingActive(false)} className={cn(button, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600')}>
              돌아가기
            </button>
            <button type="button" disabled={update.isPending} onClick={toggleActive} className={cn(button, template.active ? 'bg-red-400 text-white' : 'bg-orange-600 text-white')}>
              {template.active ? '사용 안 함 확인' : '다시 사용 확인'}
            </button>
          </div>
        </div>
      ) : (
        <div className="mt-[22px] mr-0.5 flex items-center justify-between gap-[9px]">
          <button type="button" onClick={() => setConfirmingActive(true)} className={cn(button, 'bg-zinc-600 text-white')}>
            {template.active ? '사용 안 함' : '다시 사용'}
          </button>
          <div className="flex gap-[9px]">
            <button type="button" onClick={onClose} className={cn(button, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600')}>
              취소
            </button>
            <button type="submit" disabled={update.isPending || always} className={cn(button, 'bg-orange-600 text-white')}>
              저장
            </button>
          </div>
        </div>
      )}
    </form>
  );
}
