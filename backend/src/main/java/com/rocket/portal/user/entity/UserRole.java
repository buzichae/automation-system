package com.rocket.portal.user.entity;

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

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 사용자 역할 한 줄 (user_role). 한 사람이 여러 줄을 가질 수 있고, 리더 범위는 여러 줄의 합집합.
 * <pre>
 * scope_type  scope_value
 * ORG_UNIT    org_unit.id   조직 단위 리더 — 그 조직의 모든 영역
 * AREA        area.id       영역 리더 — 모든 조직의 그 영역
 * ALL         null          전체 (관리자만. 전체 범위 리더는 없음)
 * null        null          담당자 (범위 없음, 배정된 과정만)
 * </pre>
 */
@Entity
@Table(name = "user_role")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type")
    private ScopeType scopeType;

    @Column(name = "scope_value")
    private Long scopeValue;

    /** 역할을 준 사람 (시드로 넣은 역할은 null) */
    @Column(name = "granted_by")
    private Long grantedBy;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** 역할 한 줄 만들기. 범위 형식 검사는 security/RolePolicy 와 DB CHECK(ck_user_role_scope_value)가 한다 */
    public static UserRole create(Long userId, Role role, ScopeType scopeType, Long scopeValue, Long grantedBy) {
        UserRole r = new UserRole();
        r.userId = Objects.requireNonNull(userId, "사용자 ID 가 없습니다");
        r.role = Objects.requireNonNull(role, "역할이 없습니다");
        r.scopeType = scopeType;
        r.scopeValue = scopeValue;
        r.grantedBy = grantedBy;
        return r;
    }
}
