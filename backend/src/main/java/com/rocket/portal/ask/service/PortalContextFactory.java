package com.rocket.portal.ask.service;

import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.user.entity.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NLP 에 넘기는 사용자 문맥 {@code X-Portal-Context: base64url(JSON)} (명세서 v4 README 「물어보기 연결」).
 * <pre>
 * { "id": "12", "name": "관리자 1", "role": "admin",
 *   "businesses": [{"id": 1, "name": "사업 1"}, {"id": 2, "name": "사업 2"}] }
 * </pre>
 * <ul>
 *   <li>role: 관리자 admin · 리더 leader · 담당자 member (여러 역할이면 가장 높은 것)</li>
 *   <li>businesses: 사업 <b>ID(숫자)와 이름</b> 목록 (NLP 담당과 합의). NLP 는 사업을 ID 로 구분하고 이름은 화면 표시용 →
 *       관리자가 사업 이름을 바꿔도 NLP 지식·질문의 사업이 어긋나지 않는다. 관리자는 끈 사업까지 전체
 *       (NLP 는 알려진 사업을 모두 가진 관리자만 공통 지식을 고칠 수 있다), 그 밖은 사용 중인 사업 전체</li>
 *   <li>allowed_doc_ids · allowed_intent_keys 는 보내지 않는다 (= 사업 안 전체 허용)</li>
 * </ul>
 * TODO(추후 논의): 리더·담당자도 사용 중인 사업 전체 (명세서 제안, 사업 단위 열람 범위가 따로 없음).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PortalContextFactory {

    /** NLP 가 받던 사업 이름 조건 (web_server.py: 100자 이하, 「;」 없음). ID 로 바꾼 뒤에도 NLP 가 이름을 검사할 수 있어 그대로 둔다 */
    private static final int MAX_BUSINESS_NAME = 100;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public String encode(CurrentUser user) {
        String name = jdbc.sql("SELECT name FROM app_user WHERE id = :id")
                .param("id", user.id()).query(String.class).optional().orElse(user.email());
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("id", String.valueOf(user.id()));
        context.put("name", name);
        context.put("role", role(user));
        context.put("businesses", businesses(user.isAdmin()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.writeValueAsBytes(context));
    }

    static String role(CurrentUser user) {
        if (user.isAdmin()) {
            return "admin";
        }
        return user.hasRole(Role.LEADER) ? "leader" : "member";
    }

    private List<Business> businesses(boolean all) {
        List<Business> businesses = jdbc.sql("SELECT id, name FROM business" + (all ? "" : " WHERE is_active")
                        + " ORDER BY sort_order, id")
                .query((rs, n) -> new Business(rs.getLong("id"), rs.getString("name")))
                .list();
        // NLP 가 받지 못하는 이름이 하나라도 있으면 문맥 전체가 거부되므로 그 사업만 뺀다
        List<Business> usable = businesses.stream()
                .filter(b -> b.name().length() <= MAX_BUSINESS_NAME && !b.name().contains(";"))
                .toList();
        if (usable.size() != businesses.size()) {
            log.warn("NLP 에 넘길 수 없는 사업 이름 {}개를 뺐습니다 (「;」 포함 또는 100자 초과)", businesses.size() - usable.size());
        }
        return usable;
    }

    /** 문맥의 사업 한 줄. JSON 은 {"id": 1, "name": "사업 1"} (id 는 숫자) */
    record Business(long id, String name) {
    }
}
