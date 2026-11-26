-- =====================================================================
-- V5__task_owner.sql
-- 공통 업무(영역 없는 할 일)를 맡은 사람 (운영 측 답변 11/16: 공통으로 두고 R&R 을 고를 수 있게, 필요하면 관리자가 지정)
-- 비어 있으면 지금처럼 그 과정 담당자 모두의 일, 있으면 그 사람만 담당자로서 완료·메모한다
-- 담당자가 「내가 맡기」로 고르거나 확인 범위 리더·관리자가 지정한다. 과정 담당에서 빠지면 비운다
-- =====================================================================

ALTER TABLE "task" ADD COLUMN "owner_id" BIGINT;
ALTER TABLE "task" ADD CONSTRAINT "fk_task_owner" FOREIGN KEY ("owner_id") REFERENCES "app_user" ("id");
CREATE INDEX "ix_task_owner" ON "task" ("owner_id") WHERE "owner_id" IS NOT NULL;

COMMENT ON COLUMN "task"."owner_id" IS '공통 업무(영역 없는 할 일)를 맡은 사용자 ID. NULL 이면 과정 담당자 모두';
