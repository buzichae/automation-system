package com.rocket.portal.task.entity;

/**
 * API 의 할 일 상태 (README 공통 객체 Task.status). 저장 상태({@link TaskStatus})와 마감일·오늘로 계산한다.
 * <pre>
 * OVERDUE          기한 지남 (마감일 &lt; 오늘)
 * DUE_SOON         임박 (마감까지 설정값 N 영업일 이하, 기본 3)
 * DUE_WEEK         7일 안 마감 (화면 표시만)
 * PLANNED          그 밖의 미완료
 * AWAITING_REVIEW  완료했지만 리더 확인 전 (확인이 필요한 할 일만)
 * DONE             완료
 * ALWAYS           상시 업무 (완료 없음, 메모만)
 * </pre>
 * AWAITING_REVIEW 를 상태로 둘지는 명세서에서 확인 필요(21번)로 남아 있어 임시안으로 상태에 둔다.
 * 확인이 필요한 할 일도 담당자가 완료한 시점에 완료다 (21번) → isDone 은 true.
 */
public enum TaskDisplayStatus {
    OVERDUE,
    DUE_SOON,
    DUE_WEEK,
    PLANNED,
    AWAITING_REVIEW,
    DONE,
    ALWAYS
}
