import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useAreas } from '@/features/admin/master';
import { ApiError } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import type { BaseDateType, Template } from '../api';
import { useCreateTemplate } from '../hooks';
import { BASE_LABEL } from '../labels';

type TemplateCreateDialogProps = {
  /** 등록할 사업. null이면 닫힘 */
  business: string | null;
  onDone: (template: Template) => void;
  onClose: () => void;
};

const label = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-stone-400';
const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-stone-200 outline outline-1 -outline-offset-1 outline-gray-400 disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-orange-600';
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

/** 빈 칸은 null, 숫자가 아니면 undefined(잘못된 입력) */
function parseOffset(value: string): number | null | undefined {
  if (value.trim() === '') return null;
  return /^-?\d+$/.test(value.trim()) ? Number(value) : undefined;
}

/** 빈 값은 보내지 않는다 (서버가 null로 저장) */
const optional = (value: string) => value.trim() || undefined;

/**
 * 템플릿 항목 등록 팝업 (시안 없음 — 수정 팝업 모양으로 임시 구현).
 * 사업은 상단에서 고른 사업으로 고정이다. 등록하면 그 사업의 끝나지 않은 과정에 할 일이 생긴다(서버 임시안).
 */
export function TemplateCreateDialog({ business, onDone, onClose }: TemplateCreateDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (business && !dialog.open) dialog.showModal();
    if (!business && dialog.open) dialog.close();
  }, [business]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="template-create-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto max-h-[calc(100vh-2rem)] w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-zinc-900 text-black dark:text-stone-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {business && <CreateForm key={business} business={business} onDone={onDone} onClose={onClose} />}
    </dialog>
  );
}

function CreateForm({ business, onDone, onClose }: { business: string } & Omit<TemplateCreateDialogProps, 'business'>) {
  const create = useCreateTemplate();
  const areas = useAreas();
  const areaOptions = (areas.data?.items ?? []).filter((a) => a.active).sort((a, b) => a.order - b.order).map((a) => a.name);

  const [templateKey, setTemplateKey] = useState('');
  const [name, setName] = useState('');
  const [stage, setStage] = useState('');
  const [area, setArea] = useState('');
  const [baseDate, setBaseDate] = useState<BaseDateType>('START_DATE');
  const [base, setBase] = useState('');
  const [long, setLong] = useState('');
  const [short, setShort] = useState('');
  const [needsReview, setNeedsReview] = useState(false);
  const [tags, setTags] = useState('');
  const [performer, setPerformer] = useState('');
  const [system, setSystem] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  const always = baseDate === 'ALWAYS';
  const chosenArea = areaOptions.includes(area) ? area : (areaOptions[0] ?? '');

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (!templateKey.trim() || !name.trim() || !stage.trim()) return setLocalError('템플릿 키, 할 일 이름, 단계를 입력해 주세요.');
    if (!chosenArea) return setLocalError('영역을 골라 주세요.');
    const offsets = always ? {} : { default: parseOffset(base), long: parseOffset(long), short: parseOffset(short) };
    if (Object.values(offsets).some((v) => v === undefined)) return setLocalError('오프셋은 정수(일)로 입력해 주세요.');
    if (!always && offsets.default == null && (offsets.long == null || offsets.short == null)) {
      return setLocalError('기본 오프셋을 입력하거나, 장기·단기를 모두 입력해 주세요.');
    }
    const tagList = tags.split(',').map((t) => t.trim()).filter(Boolean);
    create.mutate(
      {
        business,
        templateKey: templateKey.trim(),
        name: name.trim(),
        stage: stage.trim(),
        area: chosenArea,
        baseDate,
        offsets: offsets as { default: number | null; long: number | null; short: number | null },
        // 상시 업무는 리더 확인 대상이 아니다
        needsReview: always ? false : needsReview,
        tags: tagList.length > 0 ? tagList : undefined,
        performer: optional(performer),
        system: optional(system),
      },
      { onSuccess: onDone },
    );
  }

  const error = localError ?? (create.error ? (create.error instanceof ApiError ? create.error.message : '등록하지 못했어요. 잠시 뒤 다시 시도해 주세요.') : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col px-[34px] pb-[30px] pt-[27px]">
      <h2 id="template-create-title" className="text-lg font-bold leading-7">
        템플릿 항목 등록, {business}
      </h2>
      <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-stone-400">등록하면 이 사업의 끝나지 않은 과정에 할 일이 생겨요.</p>

      <div className="mt-[11px] flex gap-3">
        <Field id="tpl-new-key" title="템플릿 키" className="w-52 min-w-0 shrink">
          <input id="tpl-new-key" value={templateKey} onChange={(e) => setTemplateKey(e.target.value)} maxLength={30} className={field} />
        </Field>
        <Field id="tpl-new-stage" title="단계" className="w-52 min-w-0 shrink">
          <input id="tpl-new-stage" value={stage} onChange={(e) => setStage(e.target.value)} maxLength={20} className={field} />
        </Field>
      </div>
      <Field id="tpl-new-name" title="할 일 이름" className="mt-2.5 w-full">
        <input id="tpl-new-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={200} className={field} />
      </Field>
      <div className="mt-2.5 flex gap-3">
        <Field id="tpl-new-area" title="영역" className="w-52 min-w-0 shrink">
          <select id="tpl-new-area" value={chosenArea} onChange={(e) => setArea(e.target.value)} className={cn(field, 'cursor-pointer')}>
            {areaOptions.map((a) => (
              <option key={a} value={a}>
                {a}
              </option>
            ))}
          </select>
        </Field>
        <Field id="tpl-new-base" title="기준일" className="w-52 min-w-0 shrink">
          <select id="tpl-new-base" value={baseDate} onChange={(e) => setBaseDate(e.target.value as BaseDateType)} className={cn(field, 'cursor-pointer')}>
            {(Object.keys(BASE_LABEL) as BaseDateType[]).map((b) => (
              <option key={b} value={b}>
                {BASE_LABEL[b]}
              </option>
            ))}
          </select>
        </Field>
      </div>

      <div className="mt-2.5 flex gap-3">
        <Field id="tpl-new-default" title="기본 오프셋" className="min-w-0 flex-1">
          <input id="tpl-new-default" inputMode="numeric" value={base} onChange={(e) => setBase(e.target.value)} disabled={always} className={field} />
        </Field>
        <Field id="tpl-new-long" title="장기" className="min-w-0 flex-1">
          <input id="tpl-new-long" inputMode="numeric" value={long} onChange={(e) => setLong(e.target.value)} disabled={always} className={field} />
        </Field>
        <Field id="tpl-new-short" title="단기" className="min-w-0 flex-1">
          <input id="tpl-new-short" inputMode="numeric" value={short} onChange={(e) => setShort(e.target.value)} disabled={always} className={field} />
        </Field>
      </div>
      <p className="mt-1 text-[10px] font-medium leading-3 text-zinc-600 dark:text-stone-400">
        {always ? '상시 업무는 마감이 없어 오프셋을 쓰지 않아요.' : '달력일 기준, 음수는 기준일 전. 장기·단기를 비우면 기본값을 써요.'}
      </p>

      <label className="mt-2 inline-flex items-center gap-[3px] self-start text-[10px] font-medium leading-3 cursor-pointer has-disabled:cursor-not-allowed has-disabled:opacity-50">
        <input type="checkbox" checked={!always && needsReview} onChange={(e) => setNeedsReview(e.target.checked)} disabled={always} className="size-3 accent-gray-400 cursor-pointer" />
        리더 확인 필요{always && ' (상시 업무는 쓸 수 없어요)'}
      </label>

      <Field id="tpl-new-tags" title="태그 (선택, 쉼표로 구분)" className="mt-2.5 w-full">
        <input id="tpl-new-tags" value={tags} onChange={(e) => setTags(e.target.value)} className={field} />
      </Field>
      <div className="mt-2.5 flex gap-3">
        <Field id="tpl-new-performer" title="처리자 표기 (선택)" className="w-52 min-w-0 shrink">
          <input id="tpl-new-performer" value={performer} onChange={(e) => setPerformer(e.target.value)} className={field} />
        </Field>
        <Field id="tpl-new-system" title="처리 시스템 (선택)" className="w-52 min-w-0 shrink">
          <input id="tpl-new-system" value={system} onChange={(e) => setSystem(e.target.value)} className={field} />
        </Field>
      </div>

      {error && (
        <p role="alert" className="mt-3 text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      <div className="mt-[22px] mr-0.5 flex justify-end gap-[9px]">
        <button type="button" onClick={onClose} className={cn(button, 'bg-slate-50 dark:bg-zinc-800 text-zinc-900 dark:text-stone-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-zinc-600')}>
          취소
        </button>
        <button type="submit" disabled={create.isPending || areas.isPending} className={cn(button, 'bg-orange-600 text-white')}>
          등록
        </button>
      </div>
    </form>
  );
}
