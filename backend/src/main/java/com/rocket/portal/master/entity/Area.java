package com.rocket.portal.master.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 업무 영역 (area) = 한 과정 안의 업무 종류 (질의응답 3번). 목록은 GET /api/areas.
 * TODO(기준 정보 API): 관리자 등록·수정(POST·PATCH /api/admin/areas)을 만들 때 변경 메서드 추가
 */
@Entity
@Table(name = "area")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Area {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** 이 영역 담당자가 맡은 과정에서 다른 영역 할 일을 볼 수 있는지 (CSV can_view_other_areas) */
    @Column(name = "allow_cross_area_view", nullable = false)
    private boolean allowCrossAreaView;

    /** 휴가 등으로 다른 담당자에게 맡길 수 있는 영역인지 (CSV delegation_enabled) */
    @Column(name = "delegation_enabled", nullable = false)
    private boolean delegationEnabled;

    @Column(name = "is_active", nullable = false)
    private boolean active;
}
