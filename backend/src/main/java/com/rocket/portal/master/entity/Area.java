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
 * 업무 영역 (area) = 한 과정 안의 업무 종류 (질의응답 3번). 지금은 이름 조회·열람 판정에 필요한 컬럼만 둔다.
 * TODO(기준 정보 API): GET /api/areas, 관리자 수정 기능을 만들 때 나머지 컬럼(delegation_enabled 등) 추가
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
}
