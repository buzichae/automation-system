-- =====================================================================
-- V4__alert_needs_attention.sql
-- 확인 필요 항목도 메신저 알림으로 보낸다 (운영 측 답변 11/16, 질의응답 23·26번)
-- 완료 기록이 바뀐 템플릿·일정과 맞지 않는 할 일(task.needs_attention)을 관리자·확인 범위 리더에게 할 일마다 한 번
-- =====================================================================

ALTER TABLE "alert" DROP CONSTRAINT "ck_alert_stage";
ALTER TABLE "alert" ADD CONSTRAINT "ck_alert_stage" CHECK ("stage" IN ('OVERDUE', 'DUE_SOON', 'NEEDS_ATTENTION'));

COMMENT ON COLUMN "alert"."stage" IS '단계(OVERDUE=기한 지남, DUE_SOON=임박, NEEDS_ATTENTION=확인 필요)';
