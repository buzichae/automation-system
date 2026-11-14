package com.rocket.portal.admin.service;

import com.rocket.portal.admin.dto.SettingResponse;
import com.rocket.portal.alert.sender.AlertSendException;
import com.rocket.portal.alert.sender.AlertSender;
import com.rocket.portal.auth.AuthProperties;
import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.master.entity.Setting;
import com.rocket.portal.master.repository.SettingRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 관리자 설정 (08-admin-system.md, 기능 F14·F20, 질의응답 30번). 관리자 전용.
 * <pre>
 * 바꿀 수 있음   allowedDomains · alertSendTime · dueSoonBusinessDays · questionLogRetentionDays (setting 표)
 * 읽기 전용      authMode · alertChannel · webhookConfigured (환경변수) · timezone (KST 고정)
 * </pre>
 * 바꾼 항목만 감사 로그 SETTING_UPDATE 에 이전·이후 값으로 남긴다.
 */
@Service
@RequiredArgsConstructor
public class SettingService {

    private static final String AUDIT_TARGET = "SETTING";
    private static final Set<String> READ_ONLY = Set.of("authMode", "alertChannel", "webhookConfigured", "timezone");
    /** 24:00 같은 값을 다음 날 00:00 으로 바꾸지 않고 거부하도록 엄격하게 읽는다 */
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern TIME = Pattern.compile("\\d{2}:\\d{2}");
    /** 이메일 도메인 (소문자 영문·숫자·하이픈, 점으로 나뉜 두 부분 이상) */
    private static final Pattern DOMAIN = Pattern.compile("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+");
    private static final int MAX_DOMAINS = 20;
    private static final int MAX_DUE_SOON_DAYS = 30;
    private static final int MAX_RETENTION_DAYS = 3650;

    private final SettingRepository settings;
    private final AuthProperties auth;
    private final AlertSender alertSender;
    private final AuditLogger audit;
    private final Clock clock;

    @Transactional(readOnly = true)
    public SettingResponse get(CurrentUser admin) {
        RolePolicy.requireAdmin(admin);
        return toResponse(load());
    }

    /**
     * 설정 변경. 보낸 필드만 바꾼다. 읽기 전용 필드가 있으면 400, 모르는 필드는 무시.
     * questionLogRetentionDays 는 null 을 보내면 「삭제 안 함」, 안 보내면 그대로.
     */
    @Transactional
    public SettingResponse update(CurrentUser admin, JsonNode body) {
        RolePolicy.requireAdmin(admin);
        Patch patch = check(body);
        List<String> domains = patch.allowedDomains();
        LocalTime sendTime = patch.alertSendTime();
        Integer dueSoon = patch.dueSoonBusinessDays();
        boolean retentionSent = patch.retentionSent();
        Integer retention = patch.questionLogRetentionDays();
        if (domains == null && sendTime == null && dueSoon == null && !retentionSent) {
            throw invalid("바꿀 항목(allowedDomains, alertSendTime, dueSoonBusinessDays, questionLogRetentionDays)을 입력해 주세요.");
        }

        Setting s = load();
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        if (domains != null && !domains.equals(s.getAllowedLoginDomains())) {
            before.put("allowedDomains", s.getAllowedLoginDomains());
            after.put("allowedDomains", domains);
            s.changeAllowedLoginDomains(domains);
        }
        if (sendTime != null && !sendTime.equals(s.getAlertSendTime())) {
            before.put("alertSendTime", s.getAlertSendTime().format(HH_MM));
            after.put("alertSendTime", sendTime.format(HH_MM));
            s.changeAlertSendTime(sendTime);
        }
        if (dueSoon != null && dueSoon != s.getDueSoonBusinessDays()) {
            before.put("dueSoonBusinessDays", s.getDueSoonBusinessDays());
            after.put("dueSoonBusinessDays", dueSoon);
            s.changeDueSoonBusinessDays(dueSoon);
        }
        if (retentionSent && !Objects.equals(retention, s.getQuestionLogRetentionDays())) {
            before.put("questionLogRetentionDays", s.getQuestionLogRetentionDays());
            after.put("questionLogRetentionDays", retention);
            s.changeQuestionLogRetentionDays(retention);
        }

        if (!after.isEmpty()) {
            s.touch(admin.id(), OffsetDateTime.now(clock));
            settings.flush();
            Map<String, Object> changes = new LinkedHashMap<>();
            changes.put("before", before);
            changes.put("after", after);
            audit.log(AuditAction.SETTING_UPDATE, AUDIT_TARGET, s.getId(), admin.id(), changes);
        }
        return toResponse(s);
    }

    /** 보낸 값 검사만 한다 (저장 안 함). 틀리면 400, 읽기 전용 항목이 있으면 400 */
    public Patch check(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw invalid("요청 본문은 JSON 객체여야 합니다.");
        }
        for (String field : READ_ONLY) {
            if (body.has(field)) {
                throw invalid("읽기 전용 항목은 바꿀 수 없습니다. (" + field + ")");
            }
        }

        // 먼저 모두 검사하고 나서 바꾼다 (하나라도 틀리면 아무것도 바꾸지 않음)
        List<String> domains = body.has("allowedDomains") ? parseDomains(body.get("allowedDomains")) : null;
        LocalTime sendTime = body.has("alertSendTime") ? parseTime(body.get("alertSendTime")) : null;
        Integer dueSoon = body.has("dueSoonBusinessDays")
                ? parseInt(body.get("dueSoonBusinessDays"), "dueSoonBusinessDays", 0, MAX_DUE_SOON_DAYS,
                "임박 기준 영업일은 0~" + MAX_DUE_SOON_DAYS + " 사이여야 합니다.")
                : null;
        boolean retentionSent = body.has("questionLogRetentionDays");
        Integer retention = retentionSent && !body.get("questionLogRetentionDays").isNull()
                ? parseInt(body.get("questionLogRetentionDays"), "questionLogRetentionDays", 1, MAX_RETENTION_DAYS,
                "보관 일수는 1 이상이어야 합니다.")
                : null;
        return new Patch(domains, sendTime, dueSoon, retentionSent, retention);
    }

    /**
     * 바꿀 값 (보낸 항목만, 검사 통과한 값). 안 보낸 항목은 null, 보관 일수는 보냈는지(retentionSent)로 null 과 구분.
     * 설정 가져오기 미리보기도 저장 없이 같은 검사를 쓴다.
     */
    public record Patch(List<String> allowedDomains, LocalTime alertSendTime, Integer dueSoonBusinessDays,
                        boolean retentionSent, Integer questionLogRetentionDays) {
    }

    /**
     * 알림 테스트 발송 (POST /api/admin/settings/alert-test). 설정된 채널로 한 줄 보낸다.
     * 웹훅이 없거나 메신저가 받지 않으면 502 ALERT_SEND_FAILED (메시지에 이유).
     */
    public void sendTestAlert(CurrentUser admin) {
        RolePolicy.requireAdmin(admin);
        String now = OffsetDateTime.now(clock).atZoneSameInstant(ClockConfig.KST)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        try {
            alertSender.send("[업무관리 포털] 알림 테스트입니다. (" + now + " KST)\n"
                    + "이 채널로 하루 1회 할 일 목록과 마감 임박·기한 지남 알림이 옵니다.");
        } catch (AlertSendException e) {
            throw new BusinessException(ErrorCode.ALERT_SEND_FAILED,
                    ErrorCode.ALERT_SEND_FAILED.getMessage() + " " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 도우미

    private Setting load() {
        return settings.findById(Setting.SINGLE_ID)
                .orElseThrow(() -> new IllegalStateException("setting 행이 없습니다 (V1 마이그레이션 확인)"));
    }

    private SettingResponse toResponse(Setting s) {
        return new SettingResponse(auth.mode(), s.getAllowedLoginDomains(), alertSender.channel().name(),
                alertSender.isConfigured(), s.getAlertSendTime().format(HH_MM), s.getDueSoonBusinessDays(),
                s.getTimezone(), s.getQuestionLogRetentionDays());
    }

    /** 도메인 배열: 앞뒤 공백·「@」 제거, 소문자, 중복 제거(순서 유지). 빈 배열이면 제한 없음 */
    private static List<String> parseDomains(JsonNode node) {
        if (node == null || !node.isArray()) {
            throw invalid("allowedDomains 는 문자열 배열이어야 합니다.");
        }
        Set<String> result = new LinkedHashSet<>();
        for (JsonNode item : node) {
            if (!item.isString()) {
                throw invalid("allowedDomains 는 문자열 배열이어야 합니다.");
            }
            String domain = item.asString().strip().toLowerCase(Locale.ROOT);
            if (domain.startsWith("@")) {
                domain = domain.substring(1);
            }
            if (domain.length() > 100 || !DOMAIN.matcher(domain).matches()) {
                throw invalid("도메인 형식이 올바르지 않습니다: " + item.asString());
            }
            result.add(domain);
        }
        if (result.size() > MAX_DOMAINS) {
            throw invalid("허용 도메인은 " + MAX_DOMAINS + "개까지입니다.");
        }
        return new ArrayList<>(result);
    }

    private static LocalTime parseTime(JsonNode node) {
        String message = "alertSendTime 은 HH:mm 형식이어야 합니다. (예: 09:00)";
        if (node == null || !node.isString() || !TIME.matcher(node.asString()).matches()) {
            throw invalid(message);
        }
        try {
            return LocalTime.parse(node.asString(), HH_MM);
        } catch (DateTimeParseException e) {
            throw invalid(message);
        }
    }

    private static int parseInt(JsonNode node, String field, int min, int max, String rangeMessage) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToInt()) {
            throw invalid(field + " 는 정수여야 합니다.");
        }
        int value = node.asInt();
        if (value < min || value > max) {
            throw invalid(rangeMessage);
        }
        return value;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
