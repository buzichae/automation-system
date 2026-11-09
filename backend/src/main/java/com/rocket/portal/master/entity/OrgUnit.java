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
 * 조직 단위 (org_unit) = 과정을 맡는 팀 (질의응답 3번). 목록은 GET /api/org-units.
 * TODO(기준 정보 API): 관리자 등록·수정(POST·PATCH /api/admin/org-units)을 만들 때 변경 메서드 추가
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

    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** 전체 공개(폐쇄된 조직). 모든 리더·관리자에게 보이고 확인까지 가능, 담당자에게는 안 보임 (질의응답 10·15·17번) */
    @Column(name = "is_public", nullable = false)
    private boolean publicOrg;
}
