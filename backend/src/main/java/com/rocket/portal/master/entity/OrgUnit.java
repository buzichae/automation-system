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
 * 조직 단위 (org_unit). 지금은 이름 조회용으로 필요한 컬럼만 둔다.
 * TODO(기준 정보 API): GET /api/org-units, 전체 공개(is_public) 범위 판정을 만들 때 나머지 컬럼 추가
 */
@Entity
@Table(name = "org_unit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrgUnit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
