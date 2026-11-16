package com.rocket.portal.importer.service;

import com.rocket.portal.admin.dto.SettingResponse;
import com.rocket.portal.admin.service.SettingService;
import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.importer.dto.ConfigItems.AreaItem;
import com.rocket.portal.importer.dto.ConfigItems.BusinessItem;
import com.rocket.portal.importer.dto.ConfigItems.OrgUnitItem;
import com.rocket.portal.importer.dto.ConfigItems.TemplateItem;
import com.rocket.portal.importer.dto.ConfigKind;
import com.rocket.portal.importer.dto.ConfigPreviewResponse;
import com.rocket.portal.importer.dto.ConfigPreviewResponse.TargetCounts;
import com.rocket.portal.importer.dto.FieldChange;
import com.rocket.portal.importer.dto.ImportApplyResponse;
import com.rocket.portal.importer.dto.ImportCounts;
import com.rocket.portal.importer.dto.ImportIssue;
import com.rocket.portal.importer.dto.ImportRowKind;
import com.rocket.portal.master.dto.AreaRequest;
import com.rocket.portal.master.dto.AreaResponse;
import com.rocket.portal.master.dto.BusinessRequest;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.dto.OrgUnitRequest;
import com.rocket.portal.master.dto.OrgUnitResponse;
import com.rocket.portal.master.service.MasterAdminService;
import com.rocket.portal.master.service.MasterQueryService;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.template.dto.OffsetsDto;
import com.rocket.portal.template.dto.TemplateRequest;
import com.rocket.portal.template.dto.TemplateResponse;
import com.rocket.portal.template.service.TemplateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 설정 가져오기 (08-admin-system.md POST /api/admin/import, 기능 F26). 관리자 전용.
 * <pre>
 * 미리보기  설정 내보내기로 받은 JSON 을 지금 값과 비교해 추가·변경·그대로·오류를 남긴다 (import_job). 바꾸지 않는다
 * 적용     POST /api/admin/imports/{jobId}/apply (과정 가져오기와 같은 API). 오류가 하나라도 있으면 422,
 *          미리보기 뒤 바뀐 데이터가 있을 수 있어 저장한 원래 값으로 다시 판정한 뒤
 *          관리 API 와 같은 서비스(템플릿·기준 정보·설정)로 바꾼다 → 검사·할 일 재계산·감사 로그가 관리 화면과 같음
 * </pre>
 * TODO(추후 논의): 명세서에 없어 정한 것
 * <ul>
 *   <li>「이번 파일에 없음」(지금 있는데 파일에 없는 항목)은 건수만 알리고 그대로 둔다. 끌 항목은 관리 화면에서 사용 안 함으로</li>
 *   <li>템플릿이 참조하는 사업·영역이 없으면 그 항목은 오류 → lists 를 먼저 가져오도록 안내 (자동으로 만들지 않음)</li>
 *   <li>템플릿 오프셋 등이 바뀌면 템플릿 수정과 같게 미완료 할 일을 다시 계산 (완료 할 일은 기록 유지 + 확인 필요, 23번)</li>
 * </ul>
 * 감사 로그는 가져오기 1회 CONFIG_IMPORT(대상 IMPORT_JOB) + 바뀐 항목마다 관리 API 와 같은 기록(TEMPLATE_*, MASTER_*, SETTING_UPDATE).
 */
@Service
@RequiredArgsConstructor
public class ConfigImportService {

    /** 파일 최대 크기 (CSV 와 같은 5MB) */
    static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_FILE_NAME_LENGTH = 255;
    private static final String DEFAULT_FILE_NAME = "config.json";
    private static final String AUDIT_IMPORT_JOB = "IMPORT_JOB";
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final ImportJobStore store;
    private final TemplateService templateService;
    private final MasterQueryService masterQuery;
    private final MasterAdminService masterAdmin;
    private final SettingService settingService;
    private final AuditLogger audit;
    private final JsonMapper json;
    private final Clock clock;

    /**
     * 판정한 항목 하나.
     *
     * @param item       파일의 원래 값 (적용할 때 다시 판정하려고 저장)
     * @param existingId 「변경」이면 지금 항목의 ID
     * @param present    「변경」에서 바뀌는 필드 이름 (수정 API 에 넘길 값)
     */
    record Row(String target, Integer line, String key, ImportRowKind kind, List<FieldChange> changes,
               List<ImportIssue> errors, JsonNode item, Long existingId, Set<String> present) {

        static Row error(String target, int line, String key, List<ImportIssue> errors, JsonNode item) {
            return new Row(target, line, key, ImportRowKind.ERROR, List.of(), errors, item, null, Set.of());
        }

        static Row missing(String target, String key) {
            return new Row(target, null, key, ImportRowKind.MISSING, List.of(), List.of(), null, null, Set.of());
        }
    }

    // ------------------------------------------------------------------ 미리보기

    /** dryRun=true 만 받는다 (과정 가져오기와 같은 임시안). 적용은 POST /api/admin/imports/{jobId}/apply */
    @Transactional
    public ConfigPreviewResponse preview(CurrentUser user, String kindParam, boolean dryRun, MultipartFile file) {
        RolePolicy.requireAdmin(user);
        ConfigKind kind = ConfigKind.of(kindParam);
        if (!dryRun) {
            throw invalid("dryRun=true 로 미리보기한 뒤 POST /api/admin/imports/{jobId}/apply 로 적용하세요.");
        }
        if (file == null || file.isEmpty()) {
            throw invalid("설정 파일을 올려 주세요.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "파일이 너무 큽니다. 설정 파일은 5MB 까지 올릴 수 있습니다.");
        }
        JsonNode root = readFile(file, kind);

        List<Row> rows = analyze(user, kind, root);
        ImportCounts counts = count(rows);
        int items = (int) rows.stream().filter(r -> r.line() != null).count();
        long jobId = store.createJob(kind.jobType(), fileName(file.getOriginalFilename()), user.id(), items, counts);
        int rowNo = 0;
        for (Row r : rows) {
            ObjectNode raw = null;
            if (r.line() != null) {
                raw = json.createObjectNode();
                raw.put("target", r.target());
                raw.set("item", r.item());
            }
            store.insertRow(jobId, r.line() == null ? 0 : ++rowNo, r.target() + ":" + r.key(), r.kind().name(),
                    r.errors(), List.of(), raw, r.changes());
        }
        return new ConfigPreviewResponse(jobId, kind.param(), targetCounts(kind, rows), rows.stream()
                .map(r -> new ConfigPreviewResponse.Row(r.target(), r.line(), r.key(), r.kind(), r.changes(),
                        r.errors()))
                .toList());
    }

    // ------------------------------------------------------------------ 적용

    /** @param jobType TEMPLATE · LIST · SETTING ({@link ImportApplyService} 가 종류를 보고 부른다) */
    @Transactional
    public ImportApplyResponse apply(CurrentUser user, long jobId, String jobType) {
        RolePolicy.requireAdmin(user);
        ConfigKind kind = ConfigKind.ofJobType(jobType);
        ImportJobStore.Job job = store.lockJob(jobId, jobType)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "가져오기 작업을 찾을 수 없습니다."));
        if (!ImportJobStore.STATUS_PREVIEW.equals(job.status())) {
            throw new BusinessException(ErrorCode.IMPORT_NOT_APPLICABLE);
        }
        if (job.errorCount() > 0) {
            throw new BusinessException(ErrorCode.IMPORT_HAS_ERRORS);
        }

        // 미리보기 뒤 바뀐 데이터가 있을 수 있어 저장한 원래 값으로 다시 판정한다
        List<Row> rows = analyze(user, kind, rebuild(kind, store.rawJson(jobId)));
        ImportCounts counts = count(rows);
        if (counts.error() > 0) {
            throw new BusinessException(ErrorCode.IMPORT_HAS_ERRORS);
        }

        int recalculated = 0;
        for (Row r : rows) {
            if (r.kind() != ImportRowKind.ADD && r.kind() != ImportRowKind.CHANGE) {
                continue;   // 그대로·이번 파일에 없음은 바꾸지 않는다
            }
            try {
                recalculated += applyRow(user, r);
            } catch (BusinessException e) {
                // 관리 API 의 검사(길이·형식 등)에 걸리면 전체를 되돌린다
                throw new BusinessException(ErrorCode.IMPORT_HAS_ERRORS,
                        "적용하지 못했습니다. " + r.target() + " 「" + r.key() + "」: " + e.getMessage());
            }
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        store.markApplied(jobId, now, counts);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("fileName", job.fileName());
        summary.put("kind", kind.param());
        summary.put("added", counts.add());
        summary.put("changed", counts.change());
        summary.put("same", counts.same());
        summary.put("missing", counts.missing());
        summary.put("recalculatedTasks", recalculated);
        audit.log(AuditAction.CONFIG_IMPORT, AUDIT_IMPORT_JOB, jobId, user.id(), summary);
        return new ImportApplyResponse(counts.add(), counts.change(), recalculated);
    }

    /** @return 다시 계산한 미완료 할 일 수 (템플릿 변경만) */
    private int applyRow(CurrentUser user, Row r) {
        boolean add = r.kind() == ImportRowKind.ADD;
        switch (r.target()) {
            case "templates" -> {
                TemplateItem t = json.treeToValue(r.item(), TemplateItem.class);
                if (add) {
                    TemplateResponse created = templateService.create(user, templateRequest(t, null));
                    if (Boolean.FALSE.equals(t.active())) {   // 등록은 항상 사용 → 파일이 사용 안 함이면 바로 끈다
                        templateService.update(user, created.id(), templateRequest(t, false), Set.of("active"));
                    }
                    return 0;
                }
                return templateService.update(user, r.existingId(), templateRequest(t, active(t.active())), r.present())
                        .affected().recalculatedCount();
            }
            case "businesses" -> {
                BusinessItem b = json.treeToValue(r.item(), BusinessItem.class);
                if (add) {
                    masterAdmin.createBusiness(user, new BusinessRequest(norm(b.name()), b.order(), b.active()));
                } else {
                    masterAdmin.updateBusiness(user, r.existingId(), new BusinessRequest(null,
                            pick(r, "order", b.order()), pick(r, "active", b.active())));
                }
            }
            case "orgUnits" -> {
                OrgUnitItem o = json.treeToValue(r.item(), OrgUnitItem.class);
                if (add) {
                    masterAdmin.createOrgUnit(user, new OrgUnitRequest(norm(o.name()), o.order(), o.active(), o.isPublic()));
                } else {
                    masterAdmin.updateOrgUnit(user, r.existingId(), new OrgUnitRequest(null,
                            pick(r, "order", o.order()), pick(r, "active", o.active()), pick(r, "isPublic", o.isPublic())));
                }
            }
            case "areas" -> {
                AreaItem a = json.treeToValue(r.item(), AreaItem.class);
                if (add) {
                    masterAdmin.createArea(user, new AreaRequest(norm(a.code()), norm(a.name()), a.order(),
                            a.canViewOtherAreas(), a.delegationEnabled(), a.active()));
                } else {
                    masterAdmin.updateArea(user, r.existingId(), new AreaRequest(null, pick(r, "name", norm(a.name())),
                            pick(r, "order", a.order()), pick(r, "canViewOtherAreas", a.canViewOtherAreas()),
                            pick(r, "delegationEnabled", a.delegationEnabled()), pick(r, "active", a.active())));
                }
            }
            case "settings" -> {
                SettingService.Patch p = settingService.check(r.item());
                ObjectNode body = json.createObjectNode();
                if (r.present().contains("allowedDomains")) {
                    body.set("allowedDomains", json.valueToTree(p.allowedDomains()));
                }
                if (r.present().contains("alertSendTime")) {
                    body.put("alertSendTime", p.alertSendTime().format(HH_MM));
                }
                if (r.present().contains("dueSoonBusinessDays")) {
                    body.put("dueSoonBusinessDays", p.dueSoonBusinessDays());
                }
                if (r.present().contains("questionLogRetentionDays")) {
                    if (p.questionLogRetentionDays() == null) {
                        body.putNull("questionLogRetentionDays");
                    } else {
                        body.put("questionLogRetentionDays", p.questionLogRetentionDays());
                    }
                }
                settingService.update(user, body);
            }
            default -> throw new IllegalStateException("모르는 묶음: " + r.target());
        }
        return 0;
    }

    /** 수정 API 에는 바뀐 필드만 넘긴다 (null = 그대로) */
    private static <T> T pick(Row r, String field, T value) {
        return r.present().contains(field) ? value : null;
    }

    private static TemplateRequest templateRequest(TemplateItem t, Boolean active) {
        return new TemplateRequest(norm(t.business()), norm(t.templateKey()), norm(t.name()), norm(t.stage()),
                norm(t.area()), tags(t.tags()), t.baseDate(), offsets(t.offsets()), needsReview(t.needsReview()),
                null, norm(t.performer()), norm(t.system()), active);
    }

    // ------------------------------------------------------------------ 판정 (미리보기·적용 공통)

    private List<Row> analyze(CurrentUser user, ConfigKind kind, JsonNode root) {
        return switch (kind) {
            case TEMPLATES -> templates(user, root.get("templates"));
            case LISTS -> {
                List<Row> rows = new ArrayList<>(businesses(root.get("businesses")));
                rows.addAll(orgUnits(root.get("orgUnits")));
                rows.addAll(areas(root.get("areas")));
                yield rows;
            }
            case SETTINGS -> List.of(settings(user, root.get("settings")));
        };
    }

    /** 템플릿: 사업 이름 + 템플릿 키로 찾는다. 사업·영역이 없으면 오류 (lists 먼저) */
    private List<Row> templates(CurrentUser user, JsonNode items) {
        String target = "templates";
        Map<String, TemplateResponse> current = new LinkedHashMap<>();
        Set<String> businessNames = new HashSet<>();
        for (BusinessResponse b : masterQuery.businesses()) {
            businessNames.add(b.name());
            templateService.list(user, b.name()).forEach(t -> current.put(templateKey(b.name(), t.templateKey()), t));
        }
        Set<String> areaNames = masterQuery.areas().stream().map(AreaResponse::name).collect(Collectors.toSet());

        List<Row> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int line = 0;
        for (JsonNode node : items) {
            line++;
            List<ImportIssue> errors = new ArrayList<>();
            TemplateItem t = read(node, TemplateItem.class, errors);
            String business = t == null ? null : norm(t.business());
            String templateKey = t == null ? null : norm(t.templateKey());
            String key = templateKey(business, templateKey);
            TemplateResponse existing = business != null && templateKey != null ? current.remove(key) : null;
            if (t != null) {
                if (business == null) {
                    errors.add(required("business"));
                } else if (!businessNames.contains(business)) {
                    errors.add(new ImportIssue("UNKNOWN_BUSINESS",
                            "사업 「" + business + "」이(가) 없습니다. 목록(lists)을 먼저 가져오세요."));
                }
                if (templateKey == null) {
                    errors.add(required("templateKey"));
                }
                if (norm(t.name()) == null) {
                    errors.add(required("name"));
                }
                if (t.baseDate() == null) {
                    errors.add(required("baseDate"));
                }
                String area = norm(t.area());
                if (area != null && !areaNames.contains(area)) {
                    errors.add(new ImportIssue("UNKNOWN_AREA",
                            "영역 「" + area + "」이(가) 없습니다. 목록(lists)을 먼저 가져오세요."));
                }
                if (business != null && templateKey != null && !seen.add(key)) {
                    errors.add(duplicated("같은 사업·템플릿 키"));
                }
            }
            if (!errors.isEmpty()) {
                rows.add(Row.error(target, line, key, errors, node));
                continue;
            }
            if (existing == null) {
                rows.add(added(target, line, key, node));
                continue;
            }
            TemplateItem now = ConfigExportService.templateItem(existing);
            Diff d = new Diff();
            d.check("name", norm(now.name()), norm(t.name()));
            d.check("stage", norm(now.stage()), norm(t.stage()));
            d.check("area", norm(now.area()), norm(t.area()));
            d.check("tags", tags(now.tags()), tags(t.tags()));
            d.check("baseDate", now.baseDate(), t.baseDate());
            d.check("offsets", offsets(now.offsets()), offsets(t.offsets()));
            d.check("needsReview", needsReview(now.needsReview()), needsReview(t.needsReview()));
            d.check("performer", norm(now.performer()), norm(t.performer()));
            d.check("system", norm(now.system()), norm(t.system()));
            d.check("active", active(now.active()), active(t.active()));
            rows.add(d.row(target, line, key, node, existing.id()));
        }
        current.keySet().forEach(k -> rows.add(Row.missing(target, k)));
        return rows;
    }

    /** 사업: 이름으로 찾는다. 파일에 없는 값(null)은 비교하지 않는다(그대로) */
    private List<Row> businesses(JsonNode items) {
        return simpleList("businesses", items, BusinessItem.class, masterQuery.businesses(), BusinessResponse::name,
                BusinessResponse::id, BusinessItem::name, (now, b, d) -> {
                    d.checkIfGiven("order", now.order(), b.order());
                    d.checkIfGiven("active", now.active(), b.active());
                });
    }

    /** 조직 단위: 이름으로 찾는다 */
    private List<Row> orgUnits(JsonNode items) {
        return simpleList("orgUnits", items, OrgUnitItem.class, masterQuery.orgUnits(), OrgUnitResponse::name,
                OrgUnitResponse::id, OrgUnitItem::name, (now, o, d) -> {
                    d.checkIfGiven("order", now.order(), o.order());
                    d.checkIfGiven("active", now.active(), o.active());
                    d.checkIfGiven("isPublic", now.isPublic(), o.isPublic());
                });
    }

    /** 영역: code 로 찾는다 (가져오기 열 assignee_&lt;code&gt;). 이름이 다른 영역과 겹치면 오류 */
    private List<Row> areas(JsonNode items) {
        List<AreaResponse> all = masterQuery.areas();
        Map<String, String> codeByName = all.stream().collect(Collectors.toMap(AreaResponse::name, AreaResponse::code));
        Set<String> namesInFile = new HashSet<>();
        return simpleList("areas", items, AreaItem.class, all, AreaResponse::code, AreaResponse::id, AreaItem::code,
                (now, a, d) -> {
                    d.check("name", now.name(), norm(a.name()));
                    d.checkIfGiven("order", now.order(), a.order());
                    d.checkIfGiven("canViewOtherAreas", now.canViewOtherAreas(), a.canViewOtherAreas());
                    d.checkIfGiven("delegationEnabled", now.delegationEnabled(), a.delegationEnabled());
                    d.checkIfGiven("active", now.active(), a.active());
                },
                (a, errors) -> {
                    String name = norm(a.name());
                    if (name == null) {
                        errors.add(required("name"));
                        return;
                    }
                    String owner = codeByName.get(name);
                    if (owner != null && !owner.equals(norm(a.code()))) {
                        errors.add(new ImportIssue("NAME_DUPLICATED",
                                "영역 이름 「" + name + "」은(는) 다른 영역(" + owner + ")이 쓰고 있습니다."));
                    } else if (!namesInFile.add(name)) {
                        errors.add(duplicated("같은 영역 이름"));
                    }
                });
    }

    @FunctionalInterface
    private interface Compare<C, I> {
        void diff(C current, I item, Diff d);
    }

    @FunctionalInterface
    private interface Extra<I> {
        void check(I item, List<ImportIssue> errors);
    }

    private <C, I> List<Row> simpleList(String target, JsonNode items, Class<I> type, List<C> currentList,
                                        Function<C, String> currentKey, Function<C, Long> currentId,
                                        Function<I, String> itemKey, Compare<C, I> compare) {
        return simpleList(target, items, type, currentList, currentKey, currentId, itemKey, compare, (i, e) -> {
        });
    }

    /** 이름·code 하나로 찾는 목록 공통 판정 */
    private <C, I> List<Row> simpleList(String target, JsonNode items, Class<I> type, List<C> currentList,
                                        Function<C, String> currentKey, Function<C, Long> currentId,
                                        Function<I, String> itemKey, Compare<C, I> compare, Extra<I> extra) {
        Map<String, C> current = new LinkedHashMap<>();
        currentList.forEach(c -> current.put(currentKey.apply(c), c));
        List<Row> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int line = 0;
        for (JsonNode node : items) {
            line++;
            List<ImportIssue> errors = new ArrayList<>();
            I item = read(node, type, errors);
            String key = item == null ? null : norm(itemKey.apply(item));
            C existing = key != null ? current.remove(key) : null;
            if (item != null) {
                if (key == null) {
                    errors.add(required(target.equals("areas") ? "code" : "name"));
                } else if (!seen.add(key)) {
                    errors.add(duplicated(target.equals("areas") ? "같은 영역 code" : "같은 이름"));
                }
                extra.check(item, errors);
            }
            if (!errors.isEmpty()) {
                rows.add(Row.error(target, line, key, errors, node));
            } else if (existing == null) {
                rows.add(added(target, line, key, node));
            } else {
                Diff d = new Diff();
                compare.diff(existing, item, d);
                rows.add(d.row(target, line, key, node, currentId.apply(existing)));
            }
        }
        current.keySet().forEach(k -> rows.add(Row.missing(target, k)));
        return rows;
    }

    /** 설정: 파일에 있는 항목만 비교한다. 값 검사는 PATCH /api/admin/settings 와 같은 SettingService.check */
    private Row settings(CurrentUser user, JsonNode node) {
        String target = "settings";
        SettingService.Patch p;
        try {
            p = settingService.check(node);
        } catch (BusinessException e) {
            return Row.error(target, 1, target, List.of(new ImportIssue("INVALID_VALUE", e.getMessage())), node);
        }
        SettingResponse now = settingService.get(user);
        Diff d = new Diff();
        if (p.allowedDomains() != null) {
            d.check("allowedDomains", now.allowedDomains(), p.allowedDomains());
        }
        if (p.alertSendTime() != null) {
            d.check("alertSendTime", now.alertSendTime(), p.alertSendTime().format(HH_MM));
        }
        if (p.dueSoonBusinessDays() != null) {
            d.check("dueSoonBusinessDays", now.dueSoonBusinessDays(), p.dueSoonBusinessDays());
        }
        if (p.retentionSent()) {
            d.check("questionLogRetentionDays", now.questionLogRetentionDays(), p.questionLogRetentionDays());
        }
        return d.row(target, 1, target, node, null);
    }

    /** 바뀐 값 모으기 */
    private final class Diff {
        private final List<FieldChange> changes = new ArrayList<>();
        private final Set<String> fields = new LinkedHashSet<>();

        void check(String field, Object before, Object after) {
            if (!Objects.equals(before, after)) {
                changes.add(new FieldChange(field, show(before), show(after)));
                fields.add(field);
            }
        }

        /** 파일에 값이 없으면(null) 그대로 */
        void checkIfGiven(String field, Object before, Object after) {
            if (after != null) {
                check(field, before, after);
            }
        }

        Row row(String target, int line, String key, JsonNode item, Long id) {
            return new Row(target, line, key, changes.isEmpty() ? ImportRowKind.SAME : ImportRowKind.CHANGE,
                    List.copyOf(changes), List.of(), item, id, Set.copyOf(fields));
        }
    }

    private String show(Object v) {
        return switch (v) {
            case null -> null;
            case Collection<?> c -> c.stream().map(String::valueOf).collect(Collectors.joining(";"));
            case OffsetsDto o -> json.writeValueAsString(o);
            default -> String.valueOf(v);
        };
    }

    private static Row added(String target, int line, String key, JsonNode item) {
        return new Row(target, line, key, ImportRowKind.ADD, List.of(), List.of(), item, null, Set.of());
    }

    // ------------------------------------------------------------------ 파일

    /**
     * 설정 내보내기로 받은 JSON 인지 내용으로 확인한다 (format·version), kind 가 다르면 400.
     * JSON 이 아니거나 묶음 모양이 다르면 지원하지 않는 형식
     */
    private JsonNode readFile(MultipartFile file, ConfigKind kind) {
        JsonNode root;
        try {
            root = json.readTree(file.getBytes());
        } catch (IOException | JacksonException e) {
            throw unsupported();
        }
        if (root == null || !root.isObject() || !ConfigExportService.FORMAT.equals(text(root.get("format")))) {
            throw unsupported();
        }
        JsonNode version = root.get("version");
        if (version == null || !version.isInt() || version.intValue() != ConfigExportService.VERSION) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE, "지원하지 않는 설정 파일 버전입니다.");
        }
        String fileKind = text(root.get("kind"));
        if (!kind.param().equals(fileKind)) {
            throw invalid("이 파일은 " + (fileKind == null ? "종류를 알 수 없는" : fileKind) + " 파일입니다. kind="
                    + (fileKind == null ? kind.param() : fileKind) + " 로 올려 주세요.");
        }
        for (String target : kind.targets()) {
            JsonNode section = root.get(target);
            boolean ok = kind == ConfigKind.SETTINGS ? section != null && section.isObject()
                    : section != null && section.isArray();
            if (!ok) {
                throw unsupported();
            }
        }
        return root;
    }

    /** 적용할 때: 저장한 줄({target, item})을 파일 모양으로 다시 묶는다 */
    private JsonNode rebuild(ConfigKind kind, List<String> raws) {
        ObjectNode root = json.createObjectNode();
        if (kind != ConfigKind.SETTINGS) {
            kind.targets().forEach(root::putArray);
        }
        for (String raw : raws) {
            JsonNode row = json.readTree(raw);
            String target = row.get("target").asString();
            if (kind == ConfigKind.SETTINGS) {
                root.set(target, row.get("item"));
            } else {
                ((ArrayNode) root.get(target)).add(row.get("item"));
            }
        }
        return root;
    }

    private <T> T read(JsonNode node, Class<T> type, List<ImportIssue> errors) {
        if (node == null || !node.isObject()) {
            errors.add(new ImportIssue("INVALID_VALUE", "항목은 JSON 객체여야 합니다."));
            return null;
        }
        try {
            return json.treeToValue(node, type);
        } catch (JacksonException e) {
            errors.add(new ImportIssue("INVALID_VALUE", "값의 형식이 올바르지 않습니다."));
            return null;
        }
    }

    // ------------------------------------------------------------------ 도우미

    private static List<TargetCounts> targetCounts(ConfigKind kind, List<Row> rows) {
        Map<String, int[]> byTarget = new LinkedHashMap<>();
        kind.targets().forEach(t -> byTarget.put(t, new int[ImportRowKind.values().length]));
        rows.forEach(r -> byTarget.get(r.target())[r.kind().ordinal()]++);
        return byTarget.entrySet().stream().map(e -> {
            int[] n = e.getValue();
            return new TargetCounts(e.getKey(), n[ImportRowKind.ADD.ordinal()], n[ImportRowKind.CHANGE.ordinal()],
                    n[ImportRowKind.SAME.ordinal()], n[ImportRowKind.MISSING.ordinal()],
                    n[ImportRowKind.ERROR.ordinal()]);
        }).toList();
    }

    private static ImportCounts count(List<Row> rows) {
        Map<ImportRowKind, Long> byKind = new HashMap<>();
        rows.forEach(r -> byKind.merge(r.kind(), 1L, Long::sum));
        return new ImportCounts(n(byKind, ImportRowKind.ADD), n(byKind, ImportRowKind.CHANGE),
                n(byKind, ImportRowKind.SAME), n(byKind, ImportRowKind.MISSING), n(byKind, ImportRowKind.ERROR));
    }

    private static int n(Map<ImportRowKind, Long> byKind, ImportRowKind kind) {
        return byKind.getOrDefault(kind, 0L).intValue();
    }

    private static String templateKey(String business, String templateKey) {
        return (business == null ? "" : business) + " / " + (templateKey == null ? "" : templateKey);
    }

    /** 앞뒤 공백 제거, 빈 값은 null */
    private static String norm(String s) {
        if (s == null) {
            return null;
        }
        String v = s.strip();
        return v.isEmpty() ? null : v;
    }

    private static List<String> tags(List<String> tags) {
        return tags == null ? List.of() : tags.stream().map(String::strip).toList();
    }

    /** 값이 모두 없으면 null (상시 업무) */
    private static OffsetsDto offsets(OffsetsDto o) {
        return o == null || (o.defaultOffset() == null && o.longOffset() == null && o.shortOffset() == null) ? null : o;
    }

    private static boolean needsReview(Boolean b) {
        return Boolean.TRUE.equals(b);
    }

    /** 없으면 사용 */
    private static boolean active(Boolean b) {
        return !Boolean.FALSE.equals(b);
    }

    private static String text(JsonNode node) {
        return node != null && node.isString() ? node.asString() : null;
    }

    private static ImportIssue required(String field) {
        return new ImportIssue("VALUE_REQUIRED", field + " 값이 비어 있습니다.");
    }

    private static ImportIssue duplicated(String what) {
        return new ImportIssue("DUPLICATED_IN_FILE", "파일 안에 " + what + "이(가) 두 번 이상 있습니다.");
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }

    private static BusinessException unsupported() {
        return new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE,
                "지원하지 않는 파일 형식입니다. 설정 내보내기로 받은 JSON 파일을 올려 주세요.");
    }

    /** 경로를 뺀 파일 이름 (기록 표시용) */
    private static String fileName(String original) {
        if (original == null || original.isBlank()) {
            return DEFAULT_FILE_NAME;
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).strip();
        if (name.isEmpty()) {
            return DEFAULT_FILE_NAME;
        }
        return name.length() > MAX_FILE_NAME_LENGTH ? name.substring(0, MAX_FILE_NAME_LENGTH) : name;
    }
}
