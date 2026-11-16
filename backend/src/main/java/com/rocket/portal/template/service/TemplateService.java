package com.rocket.portal.template.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.Business;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.service.HolidayService;
import com.rocket.portal.schedule.BusinessDayCalculator;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.task.service.TaskGenerationService;
import com.rocket.portal.task.service.TaskGenerationService.SyncResult;
import com.rocket.portal.template.dto.OffsetsDto;
import com.rocket.portal.template.dto.PreviewRequest;
import com.rocket.portal.template.dto.PreviewResponse;
import com.rocket.portal.template.dto.TemplateRequest;
import com.rocket.portal.template.dto.TemplateResponse;
import com.rocket.portal.template.dto.TemplateUpdateResponse;
import com.rocket.portal.template.entity.BaseDateType;
import com.rocket.portal.template.entity.TaskTemplate;
import com.rocket.portal.template.entity.TaskTemplate.Content;
import com.rocket.portal.template.repository.TaskTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 할 일 템플릿 관리 (05-admin-courses.md, 기능 F04). 관리자 전용.
 * <p>
 * 템플릿을 바꾸면 이미 생긴 할 일에도 적용한다 (질의응답 23번. 명세서의 「이후 등록하는 과정부터」를 대체).
 * <pre>
 * 등록   끝나지 않은 과정에 새 할 일을 만든다 (CLAUDE.md 임시안)
 * 수정   보관되지 않은 모든 과정의 그 템플릿 할 일을 다시 맞춘다
 *        미완료 → 새 값으로 다시 계산, 완료 → 기록은 그대로, 어긋나면 needs_attention
 * </pre>
 */
@Service
@RequiredArgsConstructor
public class TemplateService {

    private static final String AUDIT_TARGET = "TASK_TEMPLATE";

    private final TaskTemplateRepository templates;
    private final BusinessRepository businesses;
    private final AreaRepository areas;
    private final CourseRepository courses;
    private final TaskGenerationService taskGeneration;
    private final HolidayService holidayService;
    private final AuditLogger audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    /** 사업의 템플릿 목록 (화면 순서대로, 사용 안 함 포함) */
    @Transactional(readOnly = true)
    public List<TemplateResponse> list(CurrentUser user, String businessName) {
        RolePolicy.requireAdmin(user);
        if (businessName == null || businessName.isBlank()) {
            throw invalid("사업을 입력해 주세요.");
        }
        Business business = business(businessName);
        Map<Long, String> areaNames = areaNames();
        return templates.findByBusinessIdOrderBySortOrderAscIdAsc(business.getId()).stream()
                .map(t -> toResponse(t, business.getName(), areaNames))
                .toList();
    }

    /** 템플릿 항목 등록 → 끝나지 않은 과정에 할 일 생성 */
    @Transactional
    public TemplateResponse create(CurrentUser user, TemplateRequest req) {
        RolePolicy.requireAdmin(user);
        if (req.business() == null || req.business().isBlank()) {
            throw invalid("사업을 입력해 주세요.");
        }
        Business business = business(req.business());
        Content content = validate(merge(null, req, ALL_FIELDS));
        if (templates.existsByBusinessIdAndTemplateKey(business.getId(), content.templateKey())) {
            throw new BusinessException(ErrorCode.KEY_DUPLICATE);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        TaskTemplate template = templates.saveAndFlush(TaskTemplate.create(business.getId(),
                templates.maxSortOrder(business.getId()) + 1, content, now));

        // TODO(추후 논의): 새 템플릿 항목을 진행 중인 과정에 적용 → 임시안대로 종료되지 않은 과정에 생성
        SyncResult result = taskGeneration.syncTemplate(template,
                courses.findByBusinessIdAndDeletedAtIsNullAndEndDateGreaterThanEqualOrderById(
                        business.getId(), LocalDate.now(clock)));

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("after", auditContent(template));
        changes.put("createdTaskCount", result.created());
        audit.log(AuditAction.TEMPLATE_CREATE, AUDIT_TARGET, template.getId(), user.id(), changes);
        return toResponse(template, business.getName(), areaNames());
    }

    /**
     * 템플릿 항목 수정. 바뀐 필드만 덮어쓰고, 그 템플릿의 할 일을 다시 맞춘다 (질의응답 23번).
     *
     * @param present 요청에 실제로 들어 있던 필드 이름 (null 로 지우기와 안 보낸 필드를 구분)
     */
    @Transactional
    public TemplateUpdateResponse update(CurrentUser user, Long id, TemplateRequest req, Set<String> present) {
        RolePolicy.requireAdmin(user);
        TaskTemplate template = templates.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "템플릿을 찾을 수 없습니다."));
        Business business = businesses.findById(template.getBusinessId()).orElseThrow();

        // 사업은 바꾸지 않는다. 옮기기 = 원래 사업에서 빼기 + 새 사업에 등록이라, 이미 생긴 할 일·완료 기록·키 중복을
        // 새로 정해야 해서 나눠서 처리한다 (잘못 넣은 쪽은 「사용 안 함」, 맞는 사업에 새로 등록).
        if (present.contains("business") && !business.getName().equals(req.business())) {
            throw invalid("템플릿의 사업은 바꿀 수 없습니다.");
        }
        if (present.contains("active") && req.active() == null) {
            throw invalid("사용 여부(active)는 true 또는 false 로 입력해 주세요.");
        }
        Map<String, Object> before = auditContent(template);
        Content content = validate(merge(template.content(), req, present));
        if (!content.templateKey().equals(template.getTemplateKey())
                && templates.existsByBusinessIdAndTemplateKey(business.getId(), content.templateKey())) {
            throw new BusinessException(ErrorCode.KEY_DUPLICATE);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        template.apply(content, now);
        boolean reactivated = present.contains("active") && template.changeActive(req.active(), now) && template.isActive();
        templates.flush();

        // 사용 안 함: 미완료 할 일은 OBSOLETE, 완료 할 일은 기록을 남기고 확인 필요 (23번 「어긋나면 확인 필요」)
        // 다시 사용: 새 항목 등록과 같은 기준으로 끝나지 않은 과정에만 다시 만든다 (끝난 과정에 기한 지남만 쌓이지 않게)
        LocalDate today = LocalDate.now(clock);
        SyncResult result = taskGeneration.syncTemplate(template, reactivated
                ? courses.findByBusinessIdAndDeletedAtIsNullAndEndDateGreaterThanEqualOrderById(business.getId(), today)
                : courses.findByBusinessIdAndDeletedAtIsNullOrderById(business.getId()));

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("before", before);
        changes.put("after", auditContent(template));
        changes.put("recalculatedCount", result.recalculated());
        changes.put("needsAttentionCount", result.flagged());
        audit.log(AuditAction.TEMPLATE_UPDATE, AUDIT_TARGET, template.getId(), user.id(), changes);

        return new TemplateUpdateResponse(toResponse(template, business.getName(), areaNames()),
                new TemplateUpdateResponse.Affected(result.recalculated(), result.flagged()));
    }

    /** 마감 미리보기. 저장하지 않는다. 공휴일은 지금 DB 의 공휴일 */
    @Transactional(readOnly = true)
    public PreviewResponse preview(CurrentUser user, PreviewRequest req) {
        RolePolicy.requireAdmin(user);
        OffsetsDto o = req.offsets();
        if (req.baseDate() == BaseDateType.ALWAYS || o == null) {
            return new PreviewResponse(null, null, null);   // 상시 업무는 마감이 없다
        }
        BusinessDayCalculator calc = new BusinessDayCalculator(holidayService.holidays());
        Function<Integer, PreviewResponse.Due> due =
                offset -> offset == null ? null : PreviewResponse.Due.of(calc.calculate(req.sampleDate(), offset));
        return new PreviewResponse(due.apply(o.defaultOffset()), due.apply(o.longOffset()), due.apply(o.shortOffset()));
    }

    // ------------------------------------------------------------------ 요청 → 내용

    private static final Set<String> ALL_FIELDS = Set.of("templateKey", "name", "stage", "area", "tags", "baseDate",
            "offsets", "needsReview", "documentId", "performer", "system");

    /** 지금 내용(등록이면 null) 위에 요청에 들어 있던 필드만 덮어쓴다 */
    private Content merge(Content base, TemplateRequest r, Set<String> present) {
        Content c = base != null ? base
                : new Content(null, null, null, null, List.of(), null, null, null, null, null, null, null, false);
        OffsetsDto offsets = present.contains("offsets") ? r.offsets()
                : new OffsetsDto(c.defaultOffset(), c.longOffset(), c.shortOffset());
        if (offsets == null) {
            offsets = new OffsetsDto(null, null, null);
        }
        return new Content(
                present.contains("templateKey") ? strip(r.templateKey()) : c.templateKey(),
                present.contains("name") ? strip(r.name()) : c.name(),
                present.contains("stage") ? strip(r.stage()) : c.stage(),
                present.contains("area") ? areaId(r.area()) : c.areaId(),
                present.contains("tags") ? (r.tags() == null ? List.of() : r.tags().stream().map(String::strip).toList())
                        : c.tags(),
                present.contains("baseDate") ? r.baseDate() : c.baseDateType(),
                offsets.defaultOffset(), offsets.longOffset(), offsets.shortOffset(),
                present.contains("performer") ? strip(r.performer()) : c.performer(),
                present.contains("system") ? strip(r.system()) : c.systemName(),
                present.contains("documentId") ? r.documentId() : c.documentId(),
                present.contains("needsReview") ? Boolean.TRUE.equals(r.needsReview()) : c.requiresLeaderCheck());
    }

    /** 합친 결과가 저장 가능한지 (필수 값, 길이, 오프셋 규칙, 문서 존재) */
    private Content validate(Content c) {
        requireText(c.templateKey(), "템플릿 키", 30);
        requireText(c.name(), "할 일 이름", 200);
        requireText(c.stage(), "단계", 20);
        if (c.areaId() == null) {
            throw invalid("영역을 입력해 주세요.");
        }
        if (c.baseDateType() == null) {
            throw invalid("기준일 종류를 입력해 주세요.");
        }
        // 상시가 아니면 어떤 길이의 과정이든 쓸 오프셋이 있어야 한다 (길이별 값이 없으면 기본값)
        if (c.baseDateType() != BaseDateType.ALWAYS && c.defaultOffset() == null
                && (c.longOffset() == null || c.shortOffset() == null)) {
            throw invalid("오프셋 기본값(default)을 입력하거나 장기(long)·단기(short)를 모두 입력해 주세요.");
        }
        if (c.tags().stream().anyMatch(String::isEmpty)) {
            throw invalid("빈 태그는 넣을 수 없습니다.");
        }
        optionalText(c.performer(), "표기 문구", 50);
        optionalText(c.systemName(), "관련 시스템", 100);
        if (c.documentId() != null && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM document WHERE id = :id)")
                .param("id", c.documentId()).query(Boolean.class).single()) {
            throw invalid("없는 문서입니다: " + c.documentId());
        }
        return c;
    }

    // ------------------------------------------------------------------ 도우미

    private Business business(String name) {
        return businesses.findFirstByNameOrderById(name.strip())
                .orElseThrow(() -> invalid("없는 사업입니다: " + name));
    }

    private Long areaId(String name) {
        if (name == null || name.isBlank()) {
            return null;   // validate 에서 「영역을 입력해 주세요」
        }
        return areas.findByName(name.strip()).map(Area::getId)
                .orElseThrow(() -> invalid("없는 영역입니다: " + name));
    }

    private Map<Long, String> areaNames() {
        return areas.findAll().stream().collect(Collectors.toMap(Area::getId, Area::getName));
    }

    private static TemplateResponse toResponse(TaskTemplate t, String businessName, Map<Long, String> areaNames) {
        return new TemplateResponse(t.getId(), t.getTemplateKey(), businessName, t.getName(), t.getStage(),
                t.getAreaId() == null ? null : areaNames.get(t.getAreaId()),
                t.getTags() == null ? List.of() : List.copyOf(t.getTags()), t.getBaseDateType(),   // tags 컬럼은 NULL 가능
                new OffsetsDto(t.defaultOffset(), t.lengthOffset(com.rocket.portal.course.entity.LengthType.LONG),
                        t.lengthOffset(com.rocket.portal.course.entity.LengthType.SHORT)),
                t.getPerformer(), t.getSystemName(), t.getDocumentId(), t.isRequiresLeaderCheck(), t.isActive());
    }

    private static Map<String, Object> auditContent(TaskTemplate t) {
        Content c = t.content();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("templateKey", c.templateKey());
        m.put("name", c.name());
        m.put("stage", c.stage());
        m.put("areaId", c.areaId());
        m.put("baseDate", c.baseDateType().name());
        m.put("offsets", new OffsetsDto(c.defaultOffset(), c.longOffset(), c.shortOffset()));
        m.put("needsReview", c.requiresLeaderCheck());
        m.put("active", t.isActive());
        return m;
    }

    private static String strip(String s) {
        return s == null ? null : s.strip();
    }

    private static void requireText(String value, String label, int max) {
        if (value == null || value.isEmpty()) {
            throw invalid(label + "을(를) 입력해 주세요.");
        }
        optionalText(value, label, max);
    }

    private static void optionalText(String value, String label, int max) {
        if (value != null && value.length() > max) {
            throw invalid(label + "은(는) " + max + "자까지 입력할 수 있습니다.");
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
