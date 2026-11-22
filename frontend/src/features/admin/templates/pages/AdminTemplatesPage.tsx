import { useState } from 'react';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { useBusinessStore } from '@/stores/business';
import type { Template } from '../api';
import { TemplateCreateDialog } from '../components/TemplateCreateDialog';
import { TemplateEditDialog } from '../components/TemplateEditDialog';
import { useTemplates } from '../hooks';
import { BASE_LABEL } from '../labels';

const cellText = 'font-medium text-neutral-700 dark:text-greyscale-300';
const strong = 'font-bold text-zinc-900 dark:text-greyscale-50';

function offsetsText(t: Template) {
  if (!t.offsets) return '-';
  const show = (n: number | null) => (n == null ? '-' : String(n));
  return `${show(t.offsets.default)} / ${show(t.offsets.long)} / ${show(t.offsets.short)}`;
}

/**
 * 할 일 템플릿 (관리자, 시안 기준). 템플릿은 사업별이라 상단에서 사업을 골라야 한다.
 * 수정은 오프셋·리더 확인만(시안 팝업). [할 일 등록]은 표 위 오른쪽, 팝업은 시안 11/22(`TemplateCreateDialog`).
 * 사용 안 함·다시 사용은 수정 팝업 왼쪽 아래(시안 없음, 임시).
 */
export function AdminTemplatesPage() {
  const business = useBusinessStore((s) => s.business);
  const templates = useTemplates(business ?? '');
  const [editing, setEditing] = useState<Template | null>(null);
  const [creating, setCreating] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  // 등록 팝업의 단계 목록: 이 사업 템플릿에 이미 있는 단계(나온 순서대로)
  const stageOptions = [...new Set((templates.data?.items ?? []).map((t) => t.stage))];

  const columns: DataTableColumn<Template>[] = [
    { key: 'key', header: '키', className: 'w-[12.2%] pl-[43px]', cell: (t) => <span className={strong}>{t.templateKey}</span> },
    {
      key: 'name',
      header: '이름',
      className: 'w-[17.9%] pl-0',
      cell: (t) => (
        <span className={strong}>
          {t.name}
          {!t.active && <span className="ml-1 text-sm font-medium text-stone-500">(사용 안 함)</span>}
        </span>
      ),
    },
    { key: 'stage', header: '단계', className: 'w-[7.7%] pl-0', cell: (t) => <span className={cellText}>{t.stage}</span> },
    { key: 'area', header: '영역', className: 'w-[8.2%] pl-0', cell: (t) => <span className={cellText}>{t.area}</span> },
    { key: 'base', header: '기준일', className: 'w-[10.7%] pl-0', cell: (t) => <span className={cellText}>{BASE_LABEL[t.baseDate]}</span> },
    { key: 'offsets', header: '오프셋(기본/장기/단기)', className: 'w-[17.4%] pl-0', cell: (t) => <span className={cellText}>{offsetsText(t)}</span> },
    { key: 'review', header: '리더 확인', className: 'w-[16.6%] pl-0', cell: (t) => <span className={`${cellText} pl-[15px]`}>{t.needsReview ? '필요' : '-'}</span> },
    {
      key: 'edit',
      header: <span className="sr-only">수정</span>,
      className: 'pl-0',
      cell: (t) => (
        <button
          type="button"
          onClick={() => {
            setNotice(null);
            setEditing(t);
          }}
          className="relative top-px rounded-lg bg-zinc-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          수정
        </button>
      ),
    },
  ];

  return (
    <div className="flex flex-col">
      <div className="flex items-end justify-between gap-4">
        <div className="flex flex-col">
          <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">할 일 템플릿</h1>
          <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">
            수정하면 미완료 할 일에도 적용돼요. 이미 끝낸 할 일이 새 규칙과 어긋나면 「확인 필요」로 표시돼요.
          </p>
        </div>
        {/* 시안(11/22): 버튼 아래끝이 표에서 9px 위 → 제목 묶음 아래끝보다 20px 내려 둔다(표는 그 아래 29px) */}
        <button
          type="button"
          disabled={business === null}
          onClick={() => {
            setNotice(null);
            setCreating(true);
          }}
          className="relative top-5 shrink-0 rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white whitespace-nowrap cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          할 일 등록
        </button>
      </div>

      {notice && (
        <p role="status" className="mt-4 text-base font-medium text-zinc-600 dark:text-greyscale-400">
          {notice}
        </p>
      )}

      <div className="mt-[29px]">
        {business === null ? (
          <EmptyState title="위에서 사업을 고르면 그 사업의 템플릿을 볼 수 있어요." />
        ) : templates.isPending ? (
          <LoadingState label="템플릿을 불러오는 중" />
        ) : templates.isError ? (
          <ErrorState title="템플릿을 불러오지 못했어요." onRetry={() => void templates.refetch()} />
        ) : templates.data.items.length === 0 ? (
          <EmptyState title="이 사업에 등록된 템플릿이 없어요." />
        ) : (
          <DataTable className="table-fixed" caption="할 일 템플릿" columns={columns} rows={templates.data.items} getRowKey={(t) => t.id} />
        )}
      </div>

      <TemplateCreateDialog
        business={creating ? business : null}
        stageOptions={stageOptions}
        onClose={() => setCreating(false)}
        onDone={(t) => {
          setCreating(false);
          setNotice(`${t.templateKey} 템플릿을 등록했어요. 이 사업의 끝나지 않은 과정에 할 일이 생겼어요.`);
        }}
      />
      <TemplateEditDialog
        template={editing}
        onClose={() => setEditing(null)}
        onDone={(t, affected) => {
          // 사용 여부가 바뀌었으면 그 결과를, 아니면 오프셋 저장 결과를 안내한다
          const toggled = editing !== null && editing.active !== t.active;
          setEditing(null);
          setNotice(
            !toggled
              ? `${t.templateKey} 템플릿을 저장했어요. 미완료 마감 ${affected.recalculatedCount}건 다시 계산 · 확인 필요 ${affected.needsAttentionCount}건`
              : t.active
                ? `${t.templateKey} 템플릿을 다시 사용해요. 끝나지 않은 과정의 할 일 ${affected.recalculatedCount}건에 반영했어요.`
                : `${t.templateKey} 템플릿을 사용 안 함으로 바꿨어요. 미완료 할 일 ${affected.recalculatedCount}건이 빠지고, 확인 필요 ${affected.needsAttentionCount}건이 생겼어요.`,
          );
        }}
      />
    </div>
  );
}
