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
 * 교육 과정 (course). 외부 키는 시스템 전체에서 유일 (질의응답 45번).
 * TODO(과정 등록 API): 등록·수정·보관 도메인 메서드는 과정 API 를 만들 때 추가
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
}
