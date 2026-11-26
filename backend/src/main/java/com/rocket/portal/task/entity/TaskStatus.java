package com.rocket.portal.task.entity;

/**
 * 할 일 저장 상태 (task.status). API 의 status(OVERDUE 등)는 이 값과 마감일로 계산한 값이다.
 * <pre>
 * TODO      미완료 (상시 업무는 계속 TODO)
 * DONE      완료
 * OBSOLETE  일정·템플릿이 바뀌어 더 이상 필요 없어진 미완료 할 일. 지우지 않고 남긴다
 * </pre>
 */
public enum TaskStatus {
    TODO,
    DONE,
    OBSOLETE
}
