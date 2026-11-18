-- =====================================================================
-- V6__alert_due_week.sql
-- 담당자 하루 1회 알림에 7일 안 마감도 넣는다 (운영 측 답변 11/17: 따로 알리지 않고 하루 1회 목록에만)
-- =====================================================================

ALTER TABLE "alert" DROP CONSTRAINT "ck_alert_stage";
ALTER TABLE "alert" ADD CONSTRAINT "ck_alert_stage"
    CHECK ("stage" IN ('OVERDUE', 'DUE_SOON', 'DUE_WEEK', 'NEEDS_ATTENTION'));

COMMENT ON COLUMN "alert"."stage" IS '단계(OVERDUE=기한 지남, DUE_SOON=임박, DUE_WEEK=7일 안 마감, NEEDS_ATTENTION=확인 필요)';
