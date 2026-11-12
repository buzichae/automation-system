package com.rocket.portal.master.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.master.dto.AreaRequest;
import com.rocket.portal.master.dto.AreaResponse;
import com.rocket.portal.master.dto.BusinessRequest;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.dto.OrgUnitRequest;
import com.rocket.portal.master.dto.OrgUnitResponse;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.Business;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 기준 정보 등록·수정 (06-admin-users-master.md POST·PATCH /api/admin/businesses · areas · org-units). 관리자 전용.
 * <pre>
 * 1. 관리자인지                                    403 FORBIDDEN
 * 2. 대상이 있는지 (수정)                          404 NOT_FOUND
 * 3. 값 형식 (이름 필수·길이, 순서 0 이상, 영역 code) 400 VALIDATION_FAILED
 * 4. 이름·code 중복                               409 NAME_DUPLICATE / CODE_DUPLICATE
 * 5. 저장 + 감사 로그 (같은 트랜잭션)
 * </pre>
 * 삭제는 없고 active=false 로 끈다. 끈 항목도 목록(GET /api/businesses 등)에는 나온다 → 지난 과정 이름 표시용.
 * 이미 연결된 과정·사용자·역할은 그대로 두고, 새로 고를 때만 화면이 숨긴다.
 */
@Service
@RequiredArgsConstructor
public class MasterAdminService {

    /** name 컬럼 길이 (business · area · org_unit 모두 VARCHAR(100)) */
    private static final int NAME_MAX_LENGTH = 100;
    /** 영역 code: 가져오기 CSV 열 이름(assignee_&lt;code&gt;)에 들어가므로 영문 소문자로 시작, 소문자·숫자·밑줄 30자 이하 */
    private static final Pattern AREA_CODE = Pattern.compile("[a-z][a-z0-9_]{0,29}");

    private static final String TARGET_BUSINESS = "BUSINESS";
    private static final String TARGET_AREA = "AREA";
    private static final String TARGET_ORG_UNIT = "ORG_UNIT";

    private final BusinessRepository businesses;
    private final AreaRepository areas;
    private final OrgUnitRepository orgUnits;
    private final AuditLogger audit;
    private final Clock clock;

    // ------------------------------------------------------------------ 사업

    @Transactional
    public BusinessResponse createBusiness(CurrentUser admin, BusinessRequest request) {
        RolePolicy.requireAdmin(admin);
        String name = requiredName(request.name());
        int order = request.order() != null ? order(request.order()) : businesses.maxSortOrder() + 1;
        if (businesses.existsByName(name)) {
            throw new BusinessException(ErrorCode.NAME_DUPLICATE);
        }
        Business b = businesses.saveAndFlush(Business.create(name, order, !Boolean.FALSE.equals(request.active())));
        audit.log(AuditAction.MASTER_CREATE, TARGET_BUSINESS, b.getId(), admin.id(), Map.of("after", snapshot(b)));
        return BusinessResponse.from(b);
    }

    @Transactional
    public BusinessResponse updateBusiness(CurrentUser admin, Long id, BusinessRequest request) {
        RolePolicy.requireAdmin(admin);
        Business b = businesses.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "사업을 찾을 수 없습니다."));
        String name = request.name() != null ? requiredName(request.name()) : null;
        Integer order = request.order() != null ? order(request.order()) : null;
        if (name != null && businesses.existsByNameAndIdNot(name, id)) {
            throw new BusinessException(ErrorCode.NAME_DUPLICATE);
        }
        Map<String, Object> before = snapshot(b);
        b.update(name, order, request.active(), OffsetDateTime.now(clock));
        businesses.flush();
        logUpdate(admin, TARGET_BUSINESS, b.getId(), before, snapshot(b));
        return BusinessResponse.from(b);
    }

    // ------------------------------------------------------------------ 영역

    @Transactional
    public AreaResponse createArea(CurrentUser admin, AreaRequest request) {
        RolePolicy.requireAdmin(admin);
        String code = areaCode(request.code());
        String name = requiredName(request.name());
        int order = request.order() != null ? order(request.order()) : areas.maxSortOrder() + 1;
        if (areas.existsByCode(code)) {
            throw new BusinessException(ErrorCode.CODE_DUPLICATE);
        }
        if (areas.existsByName(name)) {
            throw new BusinessException(ErrorCode.NAME_DUPLICATE);
        }
        Area a = areas.saveAndFlush(Area.create(code, name, order,
                Boolean.TRUE.equals(request.canViewOtherAreas()),
                Boolean.TRUE.equals(request.delegationEnabled()),
                !Boolean.FALSE.equals(request.active())));
        audit.log(AuditAction.MASTER_CREATE, TARGET_AREA, a.getId(), admin.id(), Map.of("after", snapshot(a)));
        return AreaResponse.from(a);
    }

    @Transactional
    public AreaResponse updateArea(CurrentUser admin, Long id, AreaRequest request) {
        RolePolicy.requireAdmin(admin);
        Area a = areas.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "영역을 찾을 수 없습니다."));
        // code 는 가져오기 열 이름이라 바꾸지 않는다. 같은 값을 그대로 보내는 것은 허용
        if (request.code() != null && !request.code().strip().equals(a.getCode())) {
            throw invalid("영역 코드는 바꿀 수 없습니다.");
        }
        String name = request.name() != null ? requiredName(request.name()) : null;
        Integer order = request.order() != null ? order(request.order()) : null;
        if (name != null && areas.existsByNameAndIdNot(name, id)) {
            throw new BusinessException(ErrorCode.NAME_DUPLICATE);
        }
        Map<String, Object> before = snapshot(a);
        a.update(name, order, request.canViewOtherAreas(), request.delegationEnabled(), request.active(),
                OffsetDateTime.now(clock));
        areas.flush();
        logUpdate(admin, TARGET_AREA, a.getId(), before, snapshot(a));
        return AreaResponse.from(a);
    }

    // ------------------------------------------------------------------ 조직 단위

    @Transactional
    public OrgUnitResponse createOrgUnit(CurrentUser admin, OrgUnitRequest request) {
        RolePolicy.requireAdmin(admin);
        String name = requiredName(request.name());
        int order = request.order() != null ? order(request.order()) : orgUnits.maxSortOrder() + 1;
        if (orgUnits.existsByName(name)) {
            throw new BusinessException(ErrorCode.NAME_DUPLICATE);
        }
        OrgUnit o = orgUnits.saveAndFlush(OrgUnit.create(name, order,
                !Boolean.FALSE.equals(request.active()), Boolean.TRUE.equals(request.isPublic())));
        audit.log(AuditAction.MASTER_CREATE, TARGET_ORG_UNIT, o.getId(), admin.id(), Map.of("after", snapshot(o)));
        return OrgUnitResponse.from(o);
    }

    @Transactional
    public OrgUnitResponse updateOrgUnit(CurrentUser admin, Long id, OrgUnitRequest request) {
        RolePolicy.requireAdmin(admin);
        OrgUnit o = orgUnits.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "조직 단위를 찾을 수 없습니다."));
        String name = request.name() != null ? requiredName(request.name()) : null;
        Integer order = request.order() != null ? order(request.order()) : null;
        if (name != null && orgUnits.existsByNameAndIdNot(name, id)) {
            throw new BusinessException(ErrorCode.NAME_DUPLICATE);
        }
        Map<String, Object> before = snapshot(o);
        o.update(name, order, request.active(), request.isPublic(), OffsetDateTime.now(clock));
        orgUnits.flush();
        logUpdate(admin, TARGET_ORG_UNIT, o.getId(), before, snapshot(o));
        return OrgUnitResponse.from(o);
    }

    // ------------------------------------------------------------------ 도우미

    private static String requiredName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("이름을 입력해 주세요.");
        }
        String name = raw.strip();
        if (name.length() > NAME_MAX_LENGTH) {
            throw invalid("이름은 " + NAME_MAX_LENGTH + "자 이하여야 합니다.");
        }
        return name;
    }

    private static int order(int order) {
        if (order < 0) {
            throw invalid("order 는 0 이상이어야 합니다.");
        }
        return order;
    }

    private static String areaCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("영역 코드를 입력해 주세요.");
        }
        String code = raw.strip();
        if (!AREA_CODE.matcher(code).matches()) {
            throw invalid("영역 코드는 영문 소문자로 시작하고 소문자·숫자·밑줄(_)만 30자 이하로 씁니다.");
        }
        return code;
    }

    /** 바뀐 항목이 있을 때만 남긴다 (같은 값으로 저장하면 기록 없음) */
    private void logUpdate(CurrentUser admin, String target, Long id,
                           Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object> changedBefore = new LinkedHashMap<>();
        Map<String, Object> changedAfter = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : after.entrySet()) {
            if (!Objects.equals(before.get(e.getKey()), e.getValue())) {
                changedBefore.put(e.getKey(), before.get(e.getKey()));
                changedAfter.put(e.getKey(), e.getValue());
            }
        }
        if (!changedAfter.isEmpty()) {
            audit.log(AuditAction.MASTER_UPDATE, target, id, admin.id(),
                    Map.of("before", changedBefore, "after", changedAfter));
        }
    }

    private static Map<String, Object> snapshot(Business b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", b.getName());
        m.put("order", b.getSortOrder());
        m.put("active", b.isActive());
        return m;
    }

    private static Map<String, Object> snapshot(Area a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", a.getCode());
        m.put("name", a.getName());
        m.put("order", a.getSortOrder());
        m.put("canViewOtherAreas", a.isAllowCrossAreaView());
        m.put("delegationEnabled", a.isDelegationEnabled());
        m.put("active", a.isActive());
        return m;
    }

    private static Map<String, Object> snapshot(OrgUnit o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", o.getName());
        m.put("order", o.getSortOrder());
        m.put("active", o.isActive());
        m.put("isPublic", o.isPublicOrg());
        return m;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
