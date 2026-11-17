package com.rocket.portal.user.service;

import com.rocket.portal.auth.service.LoginDomainPolicy;
import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RoleGrant;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.user.dto.ApproveRequest;
import com.rocket.portal.user.dto.ApproveResponse;
import com.rocket.portal.user.dto.RoleRequest;
import com.rocket.portal.user.dto.UserCreateRequest;
import com.rocket.portal.user.dto.UserResponse;
import com.rocket.portal.user.dto.UserUpdateRequest;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserRole;
import com.rocket.portal.user.entity.UserStatus;
import com.rocket.portal.user.repository.AppUserRepository;
import com.rocket.portal.user.repository.UserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 가입 승인과 역할 부여, 사용자 수정 (06-admin-users-master.md, 질의응답 9·12·13·29번).
 * <p>
 * 누가 무엇을 할 수 있는지는 {@link RolePolicy} 한 곳에서 판정한다. 이 서비스는 순서대로 부르기만 한다.
 * <pre>
 * 1. 승인·역할 부여를 할 수 있는 사람인지      403 FORBIDDEN
 * 2. 대상 사용자가 있는지                      404 NOT_FOUND
 * 3. 상태 확인 (승인은 승인 대기만)             409 USER_NOT_PENDING
 * 4. 이름 → ID (조직 단위·영역), 역할 줄 형식   400 VALIDATION_FAILED
 * 5. 범위 판정                                 403 OUT_OF_SCOPE / ROLE_NOT_ALLOWED
 * 6. 저장 + 감사 로그 (같은 트랜잭션)
 * </pre>
 * 사용자 미리 등록(운영 측 답변 11/16)은 관리자만. 승인과 같은 입력에 이메일을 더해 바로 활성으로 만든다.
 */
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private static final String AUDIT_TARGET = "USER";
    private static final int MAX_PAGE_SIZE = 100;
    private static final char LIKE_ESCAPE = '!';

    private final AppUserRepository users;
    private final UserRoleRepository roles;
    private final OrgUnitRepository orgUnits;
    private final AreaRepository areas;
    private final UserProfileService profiles;
    private final LoginDomainPolicy domainPolicy;
    private final AuditLogger audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    /**
     * 사용자 목록 (GET /api/admin/users). 관리자는 전체, 리더는 승인 대기만.
     *
     * @param q 이름·이메일 일부 (대소문자 무시)
     */
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> list(CurrentUser viewer, UserStatus status, String q, int page, int size) {
        UserStatus filter = RolePolicy.requireCanListUsers(viewer, status);
        if (page < 1) {
            throw invalid("page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw invalid("size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }

        Specification<AppUser> spec = (root, query, cb) -> cb.conjunction();
        if (filter != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), filter));
        }
        if (q != null && !q.isBlank()) {
            String pattern = "%" + escapeLike(q.strip().toLowerCase()) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, LIKE_ESCAPE),
                    cb.like(cb.lower(root.get("email")), pattern, LIKE_ESCAPE)));
        }
        Page<AppUser> result = users.findAll(spec, PageRequest.of(page - 1, size, Sort.by("id")));
        return PageResponse.of(result, profiles::profiles);
    }

    /** 가입 거절 (POST /api/admin/users/{id}/reject). 승인 대기 → 비활성 */
    @Transactional
    public UserResponse reject(CurrentUser approver, Long userId, String reason) {
        // 명세서 권한: 관리자 · 리더. 승인 대기는 아직 소속이 없어서 조직 단위 범위로 나누지 않는다
        RolePolicy.requireApprover(approver);
        AppUser user = findUser(userId);
        if (!user.isPending()) {
            throw new BusinessException(ErrorCode.USER_NOT_PENDING);
        }
        user.reject(OffsetDateTime.now(clock));
        users.flush();

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("before", Map.of("status", "PENDING"));
        changes.put("after", Map.of("status", user.getStatus().name()));
        changes.put("reason", reason == null || reason.isBlank() ? null : reason.strip());
        audit.log(AuditAction.USER_REJECT, AUDIT_TARGET, user.getId(), approver.id(), changes);
        return profiles.profile(user.getId());
    }

    /** 가입 승인과 역할 지정 (POST /api/admin/users/{id}/approve) */
    @Transactional
    public ApproveResponse approve(CurrentUser approver, Long userId, ApproveRequest request) {
        RolePolicy.requireApprover(approver);
        AppUser user = findUser(userId);
        if (!user.isPending()) {
            throw new BusinessException(ErrorCode.USER_NOT_PENDING);
        }

        Long orgUnitId = orgUnitId(request.orgUnit());
        Set<Long> areaIds = new LinkedHashSet<>();
        for (String name : request.areasOrEmpty()) {
            areaIds.add(areaId(name));
        }
        Set<RoleGrant> grants = toGrants(request.roles());

        // 12번: 리더는 자기 조직 단위 소속으로만 승인하고, 담당자·자기 조직 리더 역할까지만 준다
        RolePolicy.requireCanApprove(approver, orgUnitId);
        for (RoleGrant g : grants) {
            RolePolicy.requireCanGrant(approver, orgUnitId, g.role(), g.scopeType(), g.scopeValue());
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        String before = user.getName();
        user.approve(request.name(), orgUnitId, areaIds, now);
        for (RoleGrant g : grants) {
            roles.save(UserRole.create(user.getId(), g.role(), g.scopeType(), g.scopeValue(), approver.id()));
        }
        users.flush();

        int linked = linkCourseSeats(user);

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("before", Map.of("status", "PENDING", "name", before));
        changes.put("after", Map.of(
                "status", user.getStatus().name(),
                "name", user.getName(),
                "orgUnitId", orgUnitId,
                "areaIds", List.copyOf(areaIds),
                "roles", grants.stream().map(AdminUserService::auditRole).toList()));
        changes.put("linkedCourseCount", linked);
        audit.log(AuditAction.USER_APPROVE, AUDIT_TARGET, user.getId(), approver.id(), changes);

        return new ApproveResponse(profiles.profile(user.getId()), linked);
    }

    /**
     * 사용자 미리 등록 (POST /api/admin/users, 운영 측 답변 11/16). 관리자만. 승인 대기 없이 바로 활성.
     * <pre>
     * 관리자가 아님                 403 FORBIDDEN
     * 허용 도메인이 아닌 이메일      403 DOMAIN_NOT_ALLOWED (로그인과 같은 기준)
     * 이미 있는 이메일              승인 대기면 409 USER_PENDING (승인·거절로), 그 밖은 409 EMAIL_DUPLICATE
     * 조직 단위·영역·역할 형식       400 VALIDATION_FAILED (승인과 같음)
     * </pre>
     * 같은 이메일의 빈 과정 담당 자리는 승인처럼 이 사람에게 연결한다 (29번).
     */
    @Transactional
    public ApproveResponse create(CurrentUser admin, UserCreateRequest request) {
        RolePolicy.requireAdmin(admin);
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        if (!domainPolicy.isAllowed(email)) {
            throw new BusinessException(ErrorCode.DOMAIN_NOT_ALLOWED);
        }
        users.findByEmail(email).ifPresent(existing -> {
            throw new BusinessException(existing.isPending() ? ErrorCode.USER_PENDING : ErrorCode.EMAIL_DUPLICATE);
        });

        Long orgUnitId = orgUnitId(request.orgUnit());
        Set<Long> areaIds = new LinkedHashSet<>();
        for (String name : request.areasOrEmpty()) {
            areaIds.add(areaId(name));
        }
        Set<RoleGrant> grants = toGrants(request.roles());
        for (RoleGrant g : grants) {
            RolePolicy.requireCanGrant(admin, orgUnitId, g.role(), g.scopeType(), g.scopeValue());
        }

        AppUser user;
        try {
            user = users.saveAndFlush(AppUser.createActive(email, request.name(), orgUnitId, areaIds,
                    OffsetDateTime.now(clock)));
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorCode.EMAIL_DUPLICATE);   // 같은 이메일로 동시에 등록·첫 로그인
        }
        for (RoleGrant g : grants) {
            roles.save(UserRole.create(user.getId(), g.role(), g.scopeType(), g.scopeValue(), admin.id()));
        }
        users.flush();
        int linked = linkCourseSeats(user);

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("after", Map.of(
                "email", user.getEmail(),
                "status", user.getStatus().name(),
                "name", user.getName(),
                "orgUnitId", orgUnitId,
                "areaIds", List.copyOf(areaIds),
                "roles", grants.stream().map(AdminUserService::auditRole).toList()));
        changes.put("linkedCourseCount", linked);
        audit.log(AuditAction.USER_CREATE, AUDIT_TARGET, user.getId(), admin.id(), changes);
        return new ApproveResponse(profiles.profile(user.getId()), linked);
    }

    /** 29번: 과정이 먼저 등록되고 담당자가 나중에 생길 수 있다 → 같은 이메일의 빈 담당 자리를 이 사람에게 연결 */
    private int linkCourseSeats(AppUser user) {
        return jdbc.sql("""
                        UPDATE course_area_manager SET user_id = :userId
                         WHERE email = :email AND user_id IS NULL""")
                .param("userId", user.getId())
                .param("email", user.getEmail())
                .update();
    }

    /** 역할·범위 변경. 역할 줄을 통째로 교체한다 (PUT /api/admin/users/{id}/roles) */
    @Transactional
    public UserResponse replaceRoles(CurrentUser granter, Long userId, List<RoleRequest> request) {
        RolePolicy.requireApprover(granter);
        AppUser user = findUser(userId);
        // 상태는 바꾸지 않는다. 승인 대기 → 활성은 가입 승인 API 로만 (질의응답 12번)

        List<UserRole> current = roles.findByUserIdOrderById(user.getId());
        Set<RoleGrant> before = new LinkedHashSet<>();
        current.forEach(r -> before.add(new RoleGrant(r.getRole(), r.getScopeType(), r.getScopeValue())));
        Set<RoleGrant> after = toGrants(request);

        RolePolicy.requireCanReplaceRoles(granter, user.getOrgUnitId(), before, after);

        // 마지막 활성 관리자의 관리자 역할은 뺄 수 없다 (LAST_ADMIN)
        boolean removesAdmin = before.stream().anyMatch(g -> g.role() == Role.ADMIN)
                && after.stream().noneMatch(g -> g.role() == Role.ADMIN);
        if (removesAdmin && roles.countOtherActiveAdmins(user.getId()) == 0) {
            throw new BusinessException(ErrorCode.LAST_ADMIN);
        }

        // 그대로 남는 줄은 건드리지 않는다 (지정자·생성 시각 유지). 빠진 줄은 지우고, 새 줄만 추가
        for (UserRole r : current) {
            if (!after.contains(new RoleGrant(r.getRole(), r.getScopeType(), r.getScopeValue()))) {
                roles.delete(r);
            }
        }
        for (RoleGrant g : after) {
            if (!before.contains(g)) {
                roles.save(UserRole.create(user.getId(), g.role(), g.scopeType(), g.scopeValue(), granter.id()));
            }
        }
        user.touch(OffsetDateTime.now(clock));
        roles.flush();

        if (!before.equals(after)) {
            audit.log(AuditAction.USER_ROLES_CHANGE, AUDIT_TARGET, user.getId(), granter.id(), Map.of(
                    "before", before.stream().map(AdminUserService::auditRole).toList(),
                    "after", after.stream().map(AdminUserService::auditRole).toList()));
        }
        return profiles.profile(user.getId());
    }

    /**
     * 사용자 수정 (PATCH /api/admin/users/{id}). 관리자 전용 (명세서).
     * 이름·소속 조직 단위·영역·활성/비활성을 바꾼다. 역할은 PUT roles, 승인 대기는 승인·거절로.
     * 비활성으로 바꾸면 그 사람의 다음 요청부터 세션이 끊긴다(AccountStatusFilter, 41번).
     * 남은 미완료 할 일은 과정 담당 배정 변경으로 다른 사람에게 넘긴다(13번). 과정 경고에 INACTIVE_USER 로 표시된다.
     */
    @Transactional
    public UserResponse update(CurrentUser admin, Long userId, UserUpdateRequest request) {
        RolePolicy.requireAdmin(admin);
        AppUser user = findUser(userId);
        if (user.isPending()) {
            throw new BusinessException(ErrorCode.USER_PENDING);
        }
        if (request.status() == UserStatus.PENDING) {
            throw invalid("상태는 ACTIVE 또는 INACTIVE 만 지정할 수 있습니다.");
        }
        String name = null;
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw invalid("이름을 입력해 주세요.");
            }
            name = request.name();
        }
        Long orgUnitId = null;
        if (request.orgUnit() != null) {
            if (request.orgUnit().isBlank()) {
                throw invalid("소속 조직 단위를 입력해 주세요.");
            }
            orgUnitId = orgUnitId(request.orgUnit());
        }
        Set<Long> areaIds = null;
        if (request.areas() != null) {
            areaIds = new LinkedHashSet<>();
            for (String areaName : request.areas()) {
                areaIds.add(areaId(areaName));
            }
        }
        // 활성 사용자는 소속 조직 단위가 있어야 한다 (거절로 비활성이 된 사람을 다시 켤 때)
        boolean willBeActive = request.status() != null ? request.status() == UserStatus.ACTIVE
                : user.getStatus() == UserStatus.ACTIVE;
        if (willBeActive && orgUnitId == null && user.getOrgUnitId() == null) {
            throw invalid("활성 사용자는 소속 조직 단위가 필요합니다.");
        }
        // 마지막 활성 관리자는 비활성화할 수 없다
        boolean deactivates = request.status() == UserStatus.INACTIVE && user.getStatus() == UserStatus.ACTIVE;
        if (deactivates && roles.findByUserIdOrderById(user.getId()).stream().anyMatch(r -> r.getRole() == Role.ADMIN)
                && roles.countOtherActiveAdmins(user.getId()) == 0) {
            throw new BusinessException(ErrorCode.LAST_ADMIN, "마지막 관리자는 비활성화할 수 없습니다.");
        }
        Map<String, Object> before = profileSnapshot(user);
        user.update(name, orgUnitId, areaIds, request.status(), OffsetDateTime.now(clock));
        users.flush();
        Map<String, Object> after = profileSnapshot(user);
        Map<String, Object> changedBefore = new LinkedHashMap<>();
        Map<String, Object> changedAfter = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : after.entrySet()) {
            if (!Objects.equals(before.get(e.getKey()), e.getValue())) {
                changedBefore.put(e.getKey(), before.get(e.getKey()));
                changedAfter.put(e.getKey(), e.getValue());
            }
        }
        if (!changedAfter.isEmpty()) {
            audit.log(AuditAction.USER_UPDATE, AUDIT_TARGET, user.getId(), admin.id(),
                    Map.of("before", changedBefore, "after", changedAfter));
        }
        return profiles.profile(user.getId());
    }

    // ------------------------------------------------------------------ 도우미

    private static Map<String, Object> profileSnapshot(AppUser user) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", user.getName());
        m.put("status", user.getStatus().name());
        m.put("orgUnitId", user.getOrgUnitId());
        m.put("areaIds", user.getAreaIds().stream().sorted().toList());
        return m;
    }

    private AppUser findUser(Long userId) {
        return users.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "사용자를 찾을 수 없습니다."));
    }

    private Long orgUnitId(String name) {
        return orgUnits.findByName(name.strip()).map(OrgUnit::getId)
                .orElseThrow(() -> invalid("없는 조직 단위입니다: " + name));
    }

    private Long areaId(String name) {
        if (name == null || name.isBlank()) {
            throw invalid("영역 이름이 비어 있습니다.");
        }
        return areas.findByName(name.strip()).map(Area::getId)
                .orElseThrow(() -> invalid("없는 영역입니다: " + name));
    }

    /**
     * 요청의 역할 줄(이름) → RoleGrant(ID). 같은 줄이 두 번 오면 하나로 합친다.
     * 범위 형식(담당자는 범위 없음, 리더는 조직 단위·영역, 관리자는 전체)도 여기서 확인한다.
     */
    private Set<RoleGrant> toGrants(List<RoleRequest> requests) {
        Set<RoleGrant> grants = new LinkedHashSet<>();
        for (RoleRequest r : requests) {
            grants.add(toGrant(r));
        }
        return grants;
    }

    private RoleGrant toGrant(RoleRequest r) {
        boolean hasValue = r.scopeValue() != null && !r.scopeValue().isBlank();
        return switch (r.role()) {
            case ASSIGNEE -> {
                // 담당자는 범위 없이 배정된 과정만 본다
                if (r.scopeType() != null || hasValue) {
                    throw invalid("담당자 역할에는 범위를 지정하지 않습니다.");
                }
                yield new RoleGrant(Role.ASSIGNEE, null, null);
            }
            case ADMIN -> {
                // 관리자는 전체 범위 (범위를 비워 보내도 전체로 본다)
                if ((r.scopeType() != null && r.scopeType() != ScopeType.ALL) || hasValue) {
                    throw invalid("관리자 역할의 범위는 전체(ALL)만 가능합니다.");
                }
                yield new RoleGrant(Role.ADMIN, ScopeType.ALL, null);
            }
            case LEADER -> {
                // 리더는 조직 단위·영역 범위만 (전체 범위 리더는 없음). 형식 오류는 RolePolicy 가 400 으로 막는다
                if (r.scopeType() == ScopeType.ORG_UNIT && hasValue) {
                    yield new RoleGrant(Role.LEADER, ScopeType.ORG_UNIT, orgUnitId(r.scopeValue()));
                }
                if (r.scopeType() == ScopeType.AREA && hasValue) {
                    yield new RoleGrant(Role.LEADER, ScopeType.AREA, areaId(r.scopeValue()));
                }
                throw invalid("리더 역할은 조직 단위나 영역 범위로만 줄 수 있습니다.");
            }
        };
    }

    private static Map<String, Object> auditRole(RoleGrant g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", g.role().name());
        m.put("scopeType", g.scopeType() == null ? null : g.scopeType().name());
        m.put("scopeValue", g.scopeValue());
        return m;
    }

    /** LIKE 의 특수 문자(%, _, 이스케이프 문자)를 글자 그대로 찾도록 */
    private static String escapeLike(String s) {
        String esc = String.valueOf(LIKE_ESCAPE);
        return s.replace(esc, esc + esc).replace("%", esc + "%").replace("_", esc + "_");
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
