package com.rocket.portal.master.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 관리자 설정 (setting). 단일 행(id = 1, V1 마이그레이션에서 만듦).
 * 물어보기 기준값(ask_confidence_threshold · ask_candidates)은 v4 에서 NLP 설정으로 옮겨져 여기서 다루지 않는다.
 */
@Entity
@Table(name = "setting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Setting {

    /** 단일 행 ID (CHECK id = 1) */
    public static final long SINGLE_ID = 1L;

    @Id
    private Long id;

    /** 로그인 허용 이메일 도메인 (소문자). 비어 있으면 제한 없음 (LoginDomainPolicy) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "allowed_login_domains", nullable = false)
    private List<String> allowedLoginDomains;

    /** 마감 임박 기준 영업일 수 */
    @Column(name = "due_soon_business_days", nullable = false)
    private int dueSoonBusinessDays;

    /** 하루 1회 알림 발송 시각 (KST) */
    @Column(name = "alert_send_time", nullable = false)
    private LocalTime alertSendTime;

    @Column(name = "timezone", nullable = false, updatable = false)
    private String timezone;

    /** 질문 기록 보관 일수. null 이면 삭제 안 함 */
    @Column(name = "question_log_retention_days")
    private Integer questionLogRetentionDays;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public void changeAllowedLoginDomains(List<String> domains) {
        this.allowedLoginDomains = List.copyOf(domains);
    }

    public void changeDueSoonBusinessDays(int days) {
        this.dueSoonBusinessDays = days;
    }

    public void changeAlertSendTime(LocalTime time) {
        this.alertSendTime = time;
    }

    public void changeQuestionLogRetentionDays(Integer days) {
        this.questionLogRetentionDays = days;
    }

    /** 바꾼 사람·시각 기록 */
    public void touch(long actorId, OffsetDateTime now) {
        this.updatedBy = actorId;
        this.updatedAt = now;
    }
}
