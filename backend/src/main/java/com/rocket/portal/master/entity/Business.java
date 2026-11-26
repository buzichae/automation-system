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
 * 사업 (business) = 교육 사업의 종류 (질의응답 3번). 템플릿과 과정은 사업에 속한다.
 * 관리자가 등록·수정한다 (06-admin-users-master.md POST·PATCH /api/admin/businesses). 삭제 대신 사용 안 함.
 */
@Entity
@Table(name = "business")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Business {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** DB 기본값(now()) 사용 */
    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    public static Business create(String name, int sortOrder, boolean active) {
        Business b = new Business();
        b.name = name;
        b.sortOrder = sortOrder;
        b.active = active;
        return b;
    }

    /** 바뀐 값만 넘긴다 (null 은 그대로). 형식 확인은 서비스에서 먼저 한다 */
    public void update(String name, Integer sortOrder, Boolean active, OffsetDateTime at) {
        if (name != null) {
            this.name = name;
        }
        if (sortOrder != null) {
            this.sortOrder = sortOrder;
        }
        if (active != null) {
            this.active = active;
        }
        this.updatedAt = at;
    }
}
