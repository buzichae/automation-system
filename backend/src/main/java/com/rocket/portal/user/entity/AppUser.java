package com.rocket.portal.user.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * 사용자 (app_user). 이메일이 로그인 ID 이자 사람 구분 키 (동명이인 있음).
 */
@Entity
@Table(name = "app_user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppUser {

    /** name 컬럼 길이 (VARCHAR(50)) */
    static final int NAME_MAX_LENGTH = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private UserStatus status;

    @Column(name = "org_unit_id")
    private Long orgUnitId;

    @Column(name = "last_login_at")
    private OffsetDateTime lastLoginAt;

    /** DB 기본값(now()) 사용 */
    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    /** 소속 영역 (user_area). 담당자 홈의 「내 영역」 기본값 */
    @ElementCollection
    @CollectionTable(name = "user_area", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "area_id")
    private Set<Long> areaIds = new HashSet<>();

    /**
     * 처음 로그인한 사람 → 승인 대기 계정.
     * 역할·소속은 리더·관리자가 승인하면서 정한다.
     */
    public static AppUser createPending(String email, String name) {
        AppUser user = new AppUser();
        user.email = Objects.requireNonNull(email, "이메일이 없습니다");
        user.name = truncate(Objects.requireNonNull(name, "이름이 없습니다"));
        user.status = UserStatus.PENDING;
        return user;
    }

    public void recordLogin(OffsetDateTime at) {
        this.lastLoginAt = at;
        this.updatedAt = at;
    }

    public boolean isInactive() {
        return status == UserStatus.INACTIVE;
    }

    private static String truncate(String name) {
        String trimmed = name.strip();
        return trimmed.length() > NAME_MAX_LENGTH ? trimmed.substring(0, NAME_MAX_LENGTH) : trimmed;
    }
}
