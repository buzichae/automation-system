package com.rocket.portal.importer.service;

import com.rocket.portal.admin.dto.SettingResponse;
import com.rocket.portal.admin.service.SettingService;
import com.rocket.portal.importer.dto.ConfigItems.AreaItem;
import com.rocket.portal.importer.dto.ConfigItems.BusinessItem;
import com.rocket.portal.importer.dto.ConfigItems.OrgUnitItem;
import com.rocket.portal.importer.dto.ConfigItems.TemplateItem;
import com.rocket.portal.importer.dto.ConfigKind;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.service.MasterQueryService;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.template.dto.TemplateResponse;
import com.rocket.portal.template.service.TemplateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 설정 내보내기 (08-admin-system.md GET /api/admin/export, 기능 F26). 관리자 전용.
 * <pre>
 * {
 *   "format": "portal-config", "version": 1, "kind": "templates", "exportedAt": "2026-11-14T10:00:00+09:00",
 *   "templates": [ ... ]                                   (kind=templates)
 *   "businesses": [ ... ], "orgUnits": [ ... ], "areas": [ ... ]   (kind=lists)
 *   "settings": { ... }                                    (kind=settings)
 * }
 * </pre>
 * 사용 안 함(active=false) 항목도 넣는다. 웹훅 주소·비밀번호 같은 비밀값과 읽기 전용 설정(로그인 방식·채널·시간대)은 넣지 않는다.
 */
@Service
@RequiredArgsConstructor
public class ConfigExportService {

    static final String FORMAT = "portal-config";
    static final int VERSION = 1;

    private final TemplateService templateService;
    private final MasterQueryService masterQuery;
    private final SettingService settingService;
    private final JsonMapper json;
    private final Clock clock;

    /** 내려줄 파일 */
    public record Export(String fileName, byte[] body) {
    }

    @Transactional(readOnly = true)
    public Export export(CurrentUser user, String kindParam) {
        RolePolicy.requireAdmin(user);
        ConfigKind kind = ConfigKind.of(kindParam);

        ObjectNode root = json.createObjectNode();
        root.put("format", FORMAT);
        root.put("version", VERSION);
        root.put("kind", kind.param());
        root.put("exportedAt", OffsetDateTime.now(clock).toString());
        switch (kind) {
            case TEMPLATES -> root.set("templates", json.valueToTree(templates(user)));
            case LISTS -> {
                root.set("businesses", json.valueToTree(masterQuery.businesses().stream()
                        .map(b -> new BusinessItem(b.name(), b.order(), b.active())).toList()));
                root.set("orgUnits", json.valueToTree(masterQuery.orgUnits().stream()
                        .map(o -> new OrgUnitItem(o.name(), o.order(), o.active(), o.isPublic())).toList()));
                root.set("areas", json.valueToTree(masterQuery.areas().stream()
                        .map(a -> new AreaItem(a.code(), a.name(), a.order(), a.canViewOtherAreas(),
                                a.delegationEnabled(), a.active())).toList()));
            }
            case SETTINGS -> root.set("settings", json.valueToTree(settings(settingService.get(user))));
        }
        String fileName = "portal-" + kind.param() + "-"
                + LocalDate.now(clock).format(DateTimeFormatter.BASIC_ISO_DATE) + ".json";
        return new Export(fileName, json.writerWithDefaultPrettyPrinter().writeValueAsBytes(root));
    }

    /** 사업 순서 → 사업 안 화면 순서 */
    private List<TemplateItem> templates(CurrentUser user) {
        List<TemplateItem> items = new ArrayList<>();
        for (BusinessResponse b : masterQuery.businesses()) {
            for (TemplateResponse t : templateService.list(user, b.name())) {
                items.add(templateItem(t));
            }
        }
        return items;
    }

    static TemplateItem templateItem(TemplateResponse t) {
        return new TemplateItem(t.business(), t.templateKey(), t.name(), t.stage(), t.area(),
                t.tags() == null ? List.of() : t.tags(), t.baseDate(), t.offsets(), t.needsReview(),
                t.performer(), t.system(), t.active());
    }

    /** 바꿀 수 있는 항목만 (PATCH /api/admin/settings 와 같은 이름) */
    static Map<String, Object> settings(SettingResponse s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("allowedDomains", s.allowedDomains());
        m.put("alertSendTime", s.alertSendTime());
        m.put("dueSoonBusinessDays", s.dueSoonBusinessDays());
        m.put("questionLogRetentionDays", s.questionLogRetentionDays());
        return m;
    }
}
