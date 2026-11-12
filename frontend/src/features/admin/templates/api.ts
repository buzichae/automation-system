import { api } from '@/lib/api/client';

/** 마감 기준일 종류 */
export type BaseDateType = 'START_DATE' | 'END_DATE' | 'MONTHLY_CYCLE_END' | 'ALWAYS';

/** 달력일 오프셋(음수 = 기준일 전). 길이별 값이 null이면 default를 쓴다 */
export type Offsets = { default: number | null; long: number | null; short: number | null };

export type Template = {
  id: number;
  templateKey: string;
  business: string;
  name: string;
  stage: string;
  area: string;
  tags: string[];
  baseDate: BaseDateType;
  offsets: Offsets | null;
  performer: string | null;
  system: string | null;
  documentId: number | null;
  needsReview: boolean;
  /** 사용 여부. false면 사용 안 함(목록에는 남고 다시 켤 수 있다) */
  active: boolean;
};

/** 등록 요청. 사업·영역은 ID가 아니라 이름 */
export type TemplateInput = {
  business: string;
  templateKey: string;
  name: string;
  stage: string;
  area: string;
  tags?: string[];
  baseDate: BaseDateType;
  offsets: Partial<Offsets>;
  needsReview?: boolean;
  documentId?: number | null;
  performer?: string | null;
  system?: string | null;
};

/** 수정 요청: 바뀐 필드만 보낸다. 사업은 바꿀 수 없다. null을 보내면 값을 지운다 */
export type TemplatePatch = Partial<Omit<TemplateInput, 'business'>> & {
  /** 사용 여부(수정에서만). false = 사용 안 함, 등록은 항상 사용 */
  active?: boolean;
};

/** 수정으로 영향받은 할 일 수 (재계산된 미완료 건수, 새로 확인 필요가 된 완료 건수) */
export type TemplateAffected = { recalculatedCount: number; needsAttentionCount: number };

export type TemplatePreviewInput = {
  baseDate: BaseDateType;
  offsets?: Partial<Offsets>;
  /** 예시 기준일 "2026-11-30" */
  sampleDate: string;
};

/** 오프셋이 없는 칸(또는 상시 업무)은 null */
export type DuePreview = { dueDate: string; rawDate: string; shiftReason: string | null } | null;
export type TemplatePreview = { default: DuePreview; long: DuePreview; short: DuePreview };

/** 사업별 템플릿 목록. business는 필수이고 사용 안 함 항목도 포함된다 */
export function getTemplates(business: string) {
  return api<{ items: Template[] }>(`/admin/templates?business=${encodeURIComponent(business)}`);
}

export function createTemplate(input: TemplateInput) {
  return api<Template>('/admin/templates', { method: 'POST', body: JSON.stringify(input) });
}

export function updateTemplate(id: number, patch: TemplatePatch) {
  return api<Template & { affected: TemplateAffected }>(`/admin/templates/${id}`, {
    method: 'PATCH',
    body: JSON.stringify(patch),
  });
}

/** 저장하지 않고 예시 기준일의 마감을 계산한다 */
export function previewTemplate(input: TemplatePreviewInput) {
  return api<TemplatePreview>('/admin/templates/preview', { method: 'POST', body: JSON.stringify(input) });
}
