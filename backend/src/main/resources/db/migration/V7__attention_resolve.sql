-- =====================================================================
-- V7__attention_resolve.sql
-- 확인 필요 항목 「해결했다」 표시 (질의응답 23·26번, 운영 측 요청)
-- 완료 기록이 바뀐 템플릿·일정과 맞지 않아 확인 필요(task.needs_attention)가 된 할 일을
-- 확인 범위의 리더·관리자가 해결로 표시한다. 처리 기록에 ATTENTION_RESOLVE 한 줄을 남긴다 (append only)
-- =====================================================================

ALTER TABLE "completion_log" DROP CONSTRAINT "ck_completion_log_action";
ALTER TABLE "completion_log" ADD CONSTRAINT "ck_completion_log_action"
    CHECK ("action" IN ('COMPLETE', 'CANCEL', 'REVIEW', 'REVIEW_CANCEL', 'MEMO', 'ATTENTION_RESOLVE'));

COMMENT ON COLUMN "completion_log"."action" IS '동작(COMPLETE=완료, CANCEL=취소, REVIEW=확인, REVIEW_CANCEL=확인취소, MEMO=상시 업무 메모, ATTENTION_RESOLVE=확인 필요 해결)';
