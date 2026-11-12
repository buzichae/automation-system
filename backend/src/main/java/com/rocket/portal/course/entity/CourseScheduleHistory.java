package com.rocket.portal.course.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 과정 일정 변경 이력 (course_schedule_history). 추가만 하고 고치거나 지우지 않는다 (테스트 C01: 변경 이력 1건).
 */
@Entity
@Table(name = "course_schedule_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CourseScheduleHistory {

    /** 변경 경로 (CHECK: MANUAL, IMPORT) */
    public enum Source {
        MANUAL, IMPORT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "old_start_date", nullable = false)
    private LocalDate oldStartDate;

    @Column(name = "old_end_date", nullable = false)
    private LocalDate oldEndDate;

    @Column(name = "new_start_date", nullable = false)
    private LocalDate newStartDate;

    @Column(name = "new_end_date", nullable = false)
    private LocalDate newEndDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private Source source;

    /** 그대로 둔 완료 할 일 수 */
    @Column(name = "kept_done_task_count", nullable = false)
    private int keptDoneTaskCount;

    @Column(name = "import_job_id")
    private Long importJobId;

    /** 다시 계산된 미완료 할 일 수 (바뀜·새로 생김·필요 없어짐) */
    @Column(name = "recalculated_task_count", nullable = false)
    private int recalculatedTaskCount;

    @Column(name = "changed_by")
    private Long changedBy;

    @Column(name = "changed_at", nullable = false)
    private OffsetDateTime changedAt;

    /** 화면에서 직접 바꾼 일정 */
    public static CourseScheduleHistory manual(long courseId, LocalDate oldStart, LocalDate oldEnd,
                                               LocalDate newStart, LocalDate newEnd,
                                               int keptDone, int recalculated, Long changedBy, OffsetDateTime at) {
        CourseScheduleHistory h = new CourseScheduleHistory();
        h.courseId = courseId;
        h.oldStartDate = oldStart;
        h.oldEndDate = oldEnd;
        h.newStartDate = newStart;
        h.newEndDate = newEnd;
        h.source = Source.MANUAL;
        h.keptDoneTaskCount = keptDone;
        h.recalculatedTaskCount = recalculated;
        h.changedBy = changedBy;
        h.changedAt = at;
        return h;
    }

    /** CSV 가져오기로 바뀐 일정 (changedBy 는 적용한 관리자) */
    public static CourseScheduleHistory imported(long courseId, LocalDate oldStart, LocalDate oldEnd,
                                                 LocalDate newStart, LocalDate newEnd, int keptDone,
                                                 int recalculated, long importJobId, Long changedBy,
                                                 OffsetDateTime at) {
        CourseScheduleHistory h = manual(courseId, oldStart, oldEnd, newStart, newEnd, keptDone, recalculated,
                changedBy, at);
        h.source = Source.IMPORT;
        h.importJobId = importJobId;
        return h;
    }
}
