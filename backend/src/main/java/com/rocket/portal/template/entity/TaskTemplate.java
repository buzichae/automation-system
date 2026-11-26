package com.rocket.portal.template.entity;

import com.rocket.portal.course.entity.LengthType;
import com.rocket.portal.schedule.TemplateRule;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 할 일 템플릿 항목 (task_template + task_template_offset).
 * 과정이 생기면 그 사업의 사용 중인 템플릿마다 할 일이 생긴다 → {@link #toRule()} → schedule/TaskPlanner
 */
@Entity
@Table(name = "task_template")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TaskTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "business_id", nullable = false)
    private Long businessId;

    /** 사업 안에서 유일 (UNIQUE business_id, template_key) */
    @Column(name = "template_key", nullable = false)
    private String templateKey;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "stage", nullable = false)
    private String stage;

    @Column(name = "area_id")
    private Long areaId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tags")
    private List<String> tags = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "base_date_type", nullable = false)
    private BaseDateType baseDateType;

    @Column(name = "performer")
    private String performer;

    @Column(name = "system_name")
    private String systemName;

    @Column(name = "document_id")
    private Long documentId;

    /** 리더 확인 필요. 상시 업무는 켜도 할 일에는 false 로 들어간다 (완료가 없으므로) */
    @Column(name = "requires_leader_check", nullable = false)
    private boolean requiresLeaderCheck;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @BatchSize(size = 100)
    @CollectionTable(name = "task_template_offset", joinColumns = @JoinColumn(name = "template_id"))
    private Set<TemplateOffset> offsets = new HashSet<>();

    /** 템플릿 내용 (등록·수정 공통). 오프셋이 null 이면 그 줄이 없다 */
    public record Content(String templateKey, String name, String stage, Long areaId, List<String> tags,
                          BaseDateType baseDateType, Integer defaultOffset, Integer longOffset, Integer shortOffset,
                          String performer, String systemName, Long documentId, boolean requiresLeaderCheck) {
    }

    public static TaskTemplate create(Long businessId, int sortOrder, Content c, OffsetDateTime now) {
        TaskTemplate t = new TaskTemplate();
        t.businessId = Objects.requireNonNull(businessId, "사업이 없습니다");
        t.sortOrder = sortOrder;
        t.active = true;
        t.apply(c, now);
        return t;
    }

    /**
     * 사용 / 사용 안 함. 지우지 않고 꺼 둔다 (처리 기록과 연결이 남아야 함).
     * 꺼진 항목은 새 과정에 할 일을 만들지 않고, 할 일 맞추기에서 「새 계산에 없음」으로 처리된다.
     *
     * @return 값이 바뀌었으면 true
     */
    public boolean changeActive(boolean active, OffsetDateTime now) {
        if (this.active == active) {
            return false;
        }
        this.active = active;
        this.updatedAt = now;
        return true;
    }

    /** 내용 바꾸기. 오프셋은 통째로 교체한다. 상시 업무는 오프셋을 두지 않는다 */
    public void apply(Content c, OffsetDateTime now) {
        this.templateKey = c.templateKey();
        this.name = c.name();
        this.stage = c.stage();
        this.areaId = c.areaId();
        this.tags = c.tags() == null ? new ArrayList<>() : new ArrayList<>(c.tags());
        this.baseDateType = c.baseDateType();
        this.performer = c.performer();
        this.systemName = c.systemName();
        this.documentId = c.documentId();
        this.requiresLeaderCheck = c.requiresLeaderCheck();
        this.offsets.clear();
        if (c.baseDateType() != BaseDateType.ALWAYS) {
            if (c.defaultOffset() != null) {
                offsets.add(TemplateOffset.defaultOf(c.defaultOffset()));
            }
            if (c.longOffset() != null) {
                offsets.add(TemplateOffset.lengthOf(LengthType.LONG, c.longOffset()));
            }
            if (c.shortOffset() != null) {
                offsets.add(TemplateOffset.lengthOf(LengthType.SHORT, c.shortOffset()));
            }
        }
        this.updatedAt = now;
    }

    /** 지금 내용. 수정할 때 바뀐 필드만 덮어쓰는 출발점 */
    public Content content() {
        // tags 컬럼은 NULL 가능 (CSV·직접 넣은 행) → 빈 목록
        return new Content(templateKey, name, stage, areaId, tags == null ? List.of() : tags, baseDateType,
                defaultOffset(), lengthOffset(LengthType.LONG), lengthOffset(LengthType.SHORT),
                performer, systemName, documentId, requiresLeaderCheck);
    }

    public Integer defaultOffset() {
        return offsets.stream().filter(o -> o.getConditionType() == OffsetCondition.DEFAULT)
                .map(TemplateOffset::getOffsetDays).findFirst().orElse(null);
    }

    public Integer lengthOffset(LengthType lengthType) {
        return offsets.stream()
                .filter(o -> o.getConditionType() == OffsetCondition.LENGTH_TYPE
                        && o.getConditionValue().equals(lengthType.name()))
                .map(TemplateOffset::getOffsetDays).findFirst().orElse(null);
    }

    /** 할 일 계산용 값 */
    public TemplateRule toRule() {
        Map<LengthType, Integer> byLength = new EnumMap<>(LengthType.class);
        for (LengthType lt : LengthType.values()) {
            Integer v = lengthOffset(lt);
            if (v != null) {
                byLength.put(lt, v);
            }
        }
        // 상시 업무는 완료가 없어 리더 확인 대상이 아니다 (05-admin-courses)
        boolean check = requiresLeaderCheck && baseDateType != BaseDateType.ALWAYS;
        return new TemplateRule(id, areaId, baseDateType, check, defaultOffset(), byLength);
    }
}
