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
 * 조직 단위 (org_unit) = 과정을 맡는 팀 (질의응답 3번). 목록은 GET /api/org-units.
 * 관리자가 등록·수정한다 (POST·PATCH /api/admin/org-units). 삭제 대신 사용 안 함.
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

    /** DB 기본값(now()) 사용 */
    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    public static OrgUnit create(String name, int sortOrder, boolean active, boolean publicOrg) {
        OrgUnit o = new OrgUnit();
        o.name = name;
        o.sortOrder = sortOrder;
        o.active = active;
        o.publicOrg = publicOrg;
        return o;
    }

    /** 바뀐 값만 넘긴다 (null 은 그대로). 형식 확인은 서비스에서 먼저 한다 */
    public void update(String name, Integer sortOrder, Boolean active, Boolean publicOrg, OffsetDateTime at) {
        if (name != null) {
            this.name = name;
        }
        if (sortOrder != null) {
            this.sortOrder = sortOrder;
        }
        if (active != null) {
            this.active = active;
        }
        if (publicOrg != null) {
            this.publicOrg = publicOrg;
        }
        this.updatedAt = at;
    }
}
