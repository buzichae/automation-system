package com.rocket.portal.course.entity;

import com.rocket.portal.schedule.LengthTypeCalculator;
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
 * 교육 과정 (course). 외부 키는 시스템 전체에서 유일 (질의응답 45번).
 * 처리 기록이 있는 과정은 지우지 않고 보관({@link #archive})하고, 복원({@link #restore})할 수 있다 (질의응답 28번).
 */
@Entity
@Table(name = "course")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "business_id", nullable = false)
    private Long businessId;

    @Column(name = "external_key", nullable = false)
    private String externalKey;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "capacity")
    private Integer capacity;

    /** 서버가 계산한 길이 구분 (질의응답 42번, CSV 값 무시) */
    @Enumerated(EnumType.STRING)
    @Column(name = "length_type", nullable = false)
    private LengthType lengthType;

    @Column(name = "org_unit_id")
    private Long orgUnitId;

    @Column(name = "last_imported_at")
    private OffsetDateTime lastImportedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    /** 보관(삭제) 시각. 처리 기록이 있는 과정은 실제로 지우지 않고 보관 (질의응답 28번) */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "deleted_by")
    private Long deletedBy;

    /** 새 과정. 길이 구분은 서버가 날짜로 계산한다 (180일 이상 LONG) */
    public static Course create(long businessId, String externalKey, String name, LocalDate startDate,
                                LocalDate endDate, Integer capacity, Long orgUnitId) {
        Course c = new Course();
        c.businessId = businessId;
        c.externalKey = externalKey;
        c.name = name;
        c.capacity = capacity;
        c.orgUnitId = orgUnitId;
        c.setPeriod(startDate, endDate);
        return c;
    }

    /** 일정 변경. 길이 구분도 다시 계산한다 (바뀌면 미완료 할 일은 새 길이의 오프셋으로) */
    public void reschedule(LocalDate startDate, LocalDate endDate, OffsetDateTime now) {
        setPeriod(startDate, endDate);
        this.updatedAt = now;
    }

    /** 일정 외 정보 변경 (CSV 가져오기) */
    public void updateInfo(String name, Integer capacity, Long orgUnitId, OffsetDateTime now) {
        this.name = name;
        this.capacity = capacity;
        this.orgUnitId = orgUnitId;
        this.updatedAt = now;
    }

    /** 보관. 할 일·처리 기록은 그대로 두고 목록·상세에서만 사라진다 (질의응답 22·28번) */
    public void archive(long actorId, OffsetDateTime now) {
        this.deletedAt = now;
        this.deletedBy = actorId;
        this.updatedAt = now;
    }

    /** 보관한 과정을 다시 목록으로. 할 일·처리 기록은 보관 전 그대로 */
    public void restore(OffsetDateTime now) {
        this.deletedAt = null;
        this.deletedBy = null;
        this.updatedAt = now;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    private void setPeriod(LocalDate startDate, LocalDate endDate) {
        this.startDate = startDate;
        this.endDate = endDate;
        this.lengthType = LengthTypeCalculator.of(startDate, endDate);
    }
}
