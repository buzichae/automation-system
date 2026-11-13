package com.rocket.portal.course.dto;

/**
 * 과정 삭제 결과 (05-admin-courses.md DELETE /api/admin/courses/{id}).
 *
 * @param result ARCHIVED 보관(처리 기록 있음, 복원 가능) · DELETED 실제 삭제(처리 기록 없음, 복원 불가)
 */
public record CourseDeleteResponse(Long id, Result result) {

    public enum Result {
        ARCHIVED,
        DELETED
    }
}
