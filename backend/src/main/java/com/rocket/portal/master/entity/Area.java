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

import java.time.OffsetDateTime;

/**
 * 업무 영역 (area) = 한 과정 안의 업무 종류 (질의응답 3번). 목록은 GET /api/areas.
 * 관리자가 등록·수정한다 (POST·PATCH /api/admin/areas). code 는 가져오기 열 이름(assignee_&lt;code&gt;)이라 등록 후 바꾸지 않는다.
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

    /** DB 기본값(now()) 사용 */
    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    public static Area create(String code, String name, int sortOrder, boolean allowCrossAreaView,
                              boolean delegationEnabled, boolean active) {
        Area a = new Area();
        a.code = code;
        a.name = name;
        a.sortOrder = sortOrder;
        a.allowCrossAreaView = allowCrossAreaView;
        a.delegationEnabled = delegationEnabled;
        a.active = active;
        return a;
    }

    /** 바뀐 값만 넘긴다 (null 은 그대로). code 는 바꾸지 않는다 */
    public void update(String name, Integer sortOrder, Boolean allowCrossAreaView, Boolean delegationEnabled,
                       Boolean active, OffsetDateTime at) {
        if (name != null) {
            this.name = name;
        }
        if (sortOrder != null) {
            this.sortOrder = sortOrder;
        }
        if (allowCrossAreaView != null) {
            this.allowCrossAreaView = allowCrossAreaView;
        }
        if (delegationEnabled != null) {
            this.delegationEnabled = delegationEnabled;
        }
        if (active != null) {
            this.active = active;
        }
        this.updatedAt = at;
    }
}
