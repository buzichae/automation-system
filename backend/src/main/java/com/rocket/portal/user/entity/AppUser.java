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
import org.hibernate.annotations.BatchSize;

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
    @BatchSize(size = 100)   // 목록 화면에서 사용자마다 따로 읽지 않게 (N+1 방지)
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

    /**
     * 관리자가 미리 등록한 사용자 (운영 측 답변 11/16). 승인 대기 없이 바로 활성이라 처음 로그인하면 바로 쓴다.
     *
     * @param areaIds 소속 영역. 한 사람당 0개 또는 1개
     */
    public static AppUser createActive(String email, String name, Long orgUnitId, Set<Long> areaIds,
                                       OffsetDateTime at) {
        AppUser user = createPending(email, name);
        user.approve(name, orgUnitId, areaIds, at);
        return user;
    }

    /**
     * 가입 승인: 승인 대기 → 활성, 이름·소속 조직 단위·영역을 정한다 (질의응답 9·12번).
     * 이름은 승인하면서 입력한다 (운영 측 답변 11/16). 상태 확인(승인 대기인지)은 서비스에서 먼저 한다.
     *
     * @param areaIds 소속 영역. 한 사람당 0개 또는 1개 (운영 측 답변)
     */
    public void approve(String name, Long orgUnitId, Set<Long> areaIds, OffsetDateTime at) {
        this.name = truncate(Objects.requireNonNull(name, "이름이 없습니다"));
        this.status = UserStatus.ACTIVE;
        this.orgUnitId = Objects.requireNonNull(orgUnitId, "소속 조직 단위가 없습니다");
        this.areaIds.clear();
        this.areaIds.addAll(areaIds);
        this.updatedAt = at;
    }

    /** 가입 거절: 승인 대기 → 비활성 (06-admin-users reject). 상태 확인은 서비스에서 먼저 한다 */
    public void reject(OffsetDateTime at) {
        this.status = UserStatus.INACTIVE;
        this.updatedAt = at;
    }

    /**
     * 관리자 사용자 수정 (PATCH /api/admin/users/{id}). 바뀐 값만 넘긴다(null = 그대로).
     * 형식·상태 확인(승인 대기는 안 됨, 마지막 관리자)은 서비스에서 먼저 한다.
     *
     * @param areaIds null 이면 그대로, 빈 집합이면 영역 없음
     */
    public void update(String name, Long orgUnitId, Set<Long> areaIds, UserStatus status, OffsetDateTime at) {
        if (name != null) {
            this.name = truncate(name);
        }
        if (orgUnitId != null) {
            this.orgUnitId = orgUnitId;
        }
        if (areaIds != null) {
            this.areaIds.clear();
            this.areaIds.addAll(areaIds);
        }
        if (status != null) {
            this.status = status;
        }
        this.updatedAt = at;
    }

    public boolean isPending() {
        return status == UserStatus.PENDING;
    }

    public void touch(OffsetDateTime at) {
        this.updatedAt = at;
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
