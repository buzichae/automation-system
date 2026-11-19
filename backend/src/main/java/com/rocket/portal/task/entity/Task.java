package com.rocket.portal.task.entity;

import com.rocket.portal.schedule.PlannedTask;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 할 일 (task). 과정 × 템플릿 × 주기 하나. 담당자 칸은 없다 (과정 × 영역 담당자 = course_area_manager).
 * <p>
 * completed_*, reviewed_* 는 처리 기록(completion_log)의 캐시다. 기록은 처리 서비스(TaskActionService)가 함께 남긴다.
 */
@Entity
@Table(name = "task")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "template_id", nullable = false)
    private Long templateId;

    @Column(name = "area_id")
    private Long areaId;

    /**
     * 공통 업무(영역 없는 할 일)를 맡은 사람 (운영 측 답변 11/16). null 이면 과정 담당자 모두.
     * 영역이 있는 할 일은 과정 × 영역 담당자가 맡으므로 항상 null
     */
    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "cycle_no", nullable = false)
    private int cycleNo;

    @Column(name = "cycle_start_date")
    private LocalDate cycleStartDate;

    @Column(name = "cycle_end_date")
    private LocalDate cycleEndDate;

    @Column(name = "calculated_date")
    private LocalDate calculatedDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "base_date")
    private LocalDate baseDate;

    @Column(name = "offset_days")
    private Integer offsetDays;

    @Column(name = "shift_reason")
    private String shiftReason;

    @Column(name = "requires_leader_check", nullable = false)
    private boolean requiresLeaderCheck;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TaskStatus status;

    @Column(name = "completed_by")
    private Long completedBy;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private OffsetDateTime reviewedAt;

    /** 동시 완료 방지 (하나만 성공) */
    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    /** 완료된 할 일이 바뀐 일정·템플릿과 맞지 않음 → 「확인 필요 항목」 (질의응답 23·26번) */
    @Column(name = "needs_attention", nullable = false)
    private boolean needsAttention;

    /**
     * 마감 임박 알림 다시 보내기 기준 시각 (alert/service/AlertDigestService). 마감일이 바뀌거나(밀림·당겨짐 모두) 완료되면
     * 지금으로 바꾼다 → 그 전에 보낸 마감 임박 알림은 보낸 것으로 치지 않아, 다시 임박이 되면 한 번 더 보낸다
     */
    @Column(name = "alert_reset_at")
    private OffsetDateTime alertResetAt;

    /** 계산 결과로 새 할 일 */
    public static Task create(long courseId, PlannedTask p) {
        Task t = new Task();
        t.courseId = courseId;
        t.templateId = p.templateId();
        t.cycleNo = p.cycleNo();
        t.status = TaskStatus.TODO;
        t.copyPlan(p);
        return t;
    }

    public boolean isTodo() {
        return status == TaskStatus.TODO;
    }

    /** 미완료 할 일을 새 계산 결과로 맞춘다. @return 바뀐 값이 있으면 true */
    public boolean replan(PlannedTask p, OffsetDateTime now) {
        requireTodo();
        if (samePlan(p)) {
            return false;
        }
        resetAlertIfDueChanges(p, now);
        copyPlan(p);
        this.updatedAt = now;
        return true;
    }

    /** 공통 업무를 맡을 사람을 정한다 (null 이면 비움). 판정(영역 없음·미완료·권한)은 서비스에서 먼저 한다 */
    public void changeOwner(Long userId, OffsetDateTime now) {
        this.ownerId = userId;
        this.updatedAt = now;
    }

    /** 완료 처리. 처리 기록(completion_log)은 부르는 쪽에서 남긴다. 동시 완료는 @Version 으로 하나만 성공 */
    public void complete(long userId, OffsetDateTime now) {
        requireTodo();
        this.status = TaskStatus.DONE;
        this.completedBy = userId;
        this.completedAt = now;
        this.updatedAt = now;
        this.alertResetAt = now;   // 완료 → 취소로 다시 미완료가 되면 마감 임박 알림을 다시 보냄
    }

    /**
     * 완료 취소 (질의응답 22번, 테스트 C02). 리더 확인도 함께 풀고, 마감은 지금 일정으로 다시 계산한 값으로 맞춘다.
     * 완료 뒤 어긋나 있던 확인 필요 표시도 새 계산에 맞췄으므로 해제한다.
     *
     * @param p 지금 일정으로 계산한 이 할 일. null 이면 지금 계산에 없음(주기가 사라짐·템플릿 사용 안 함) → OBSOLETE
     */
    public void cancelCompletion(PlannedTask p, OffsetDateTime now) {
        if (status != TaskStatus.DONE) {
            throw new IllegalStateException("완료된 할 일만 취소할 수 있습니다 (할 일 " + id + ", " + status + ")");
        }
        this.completedBy = null;
        this.completedAt = null;
        this.reviewedBy = null;
        this.reviewedAt = null;
        this.needsAttention = false;
        this.updatedAt = now;
        if (p == null) {
            this.status = TaskStatus.OBSOLETE;
            return;
        }
        this.status = TaskStatus.TODO;
        resetAlertIfDueChanges(p, now);
        copyPlan(p);
    }

    /** 리더 확인 (질의응답 21번). 완료 상태는 그대로이고 「확인했다」는 기록만 더한다 */
    public void review(long userId, OffsetDateTime now) {
        if (status != TaskStatus.DONE || !requiresLeaderCheck || reviewedAt != null) {
            throw new IllegalStateException("확인할 수 없는 할 일입니다 (할 일 " + id + ")");
        }
        this.reviewedBy = userId;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    /** 리더 확인만 취소. 완료는 그대로 두고 다시 확인 대기가 된다 */
    public void cancelReview(OffsetDateTime now) {
        if (reviewedAt == null) {
            throw new IllegalStateException("확인된 할 일이 아닙니다 (할 일 " + id + ")");
        }
        this.reviewedBy = null;
        this.reviewedAt = null;
        this.updatedAt = now;
    }

    /** 미완료 할 일이 더 이상 필요 없음 (주기가 사라졌거나 템플릿이 빠짐). 지우지 않는다 */
    public void obsolete(OffsetDateTime now) {
        requireTodo();
        this.status = TaskStatus.OBSOLETE;
        this.updatedAt = now;
    }

    /**
     * 완료된 할 일이 새 계산과 맞는지 본다 (질의응답 23·26번). 완료 기록은 그대로 두고, 어긋나면 확인 필요로 표시만 한다.
     *
     * @param p 새 계산 결과. null 이면 새 계산에 이 할 일이 없다 (주기가 사라짐 등)
     * @return 이번에 새로 확인 필요가 된 경우 true
     */
    public boolean flagIfOutdated(PlannedTask p, OffsetDateTime now) {
        if (status != TaskStatus.DONE || needsAttention || !planDiffers(p)) {
            return false;
        }
        this.needsAttention = true;
        this.updatedAt = now;
        return true;
    }

    /**
     * 일정 변경 때의 완료 할 일 판정 (질의응답 26번, 테스트 C01). 완료 기록은 그대로 두고,
     * <b>월 주기 기간이 달라졌거나 그 주기가 없어진 경우만</b> 확인 필요로 표시한다.
     * 주기가 아닌 할 일(시작일·종료일 기준)은 마감이 달라져도 완료 기록 그대로 (C01: needsAttentionCount 0).
     *
     * @return 이번에 새로 확인 필요가 된 경우 true
     */
    public boolean flagIfCycleChanged(PlannedTask p, OffsetDateTime now) {
        if (status != TaskStatus.DONE || needsAttention || !cycleDiffers(p)) {
            return false;
        }
        this.needsAttention = true;
        this.updatedAt = now;
        return true;
    }

    /**
     * 확인 필요 해결 표시 (질의응답 23·26번, 운영 측 요청). 완료 기록·리더 확인·마감은 그대로 두고 표시만 끈다.
     * TODO(추후 논의): 완료 할 일은 계산값을 바꾸지 않으므로, 해결한 뒤 같은 템플릿을 다시 고치거나 과정 일정을 다시 바꾸면
     * 이미 해결한 어긋남으로도 다시 확인 필요가 된다. 해결할 때 새 계산을 받아들일지 정해지면 여기서 처리
     */
    public void resolveAttention(OffsetDateTime now) {
        if (!needsAttention) {
            throw new IllegalStateException("확인 필요가 아닌 할 일입니다 (할 일 " + id + ")");
        }
        this.needsAttention = false;
        this.updatedAt = now;
    }

    /** 새 계산과 값이 다른지 (미리보기·템플릿 변경 판정). p 가 null 이면 새 계산에 없음 */
    public boolean planDiffers(PlannedTask p) {
        return p == null || !samePlan(p);
    }

    /** 일정 변경 기준으로 어긋났는지: 새 계산에 없거나, 월 주기 할 일의 주기 기간이 달라짐 */
    public boolean cycleDiffers(PlannedTask p) {
        if (p == null) {
            return true;
        }
        return cycleNo > 0 && !(Objects.equals(cycleStartDate, p.cycleStartDate())
                && Objects.equals(cycleEndDate, p.cycleEndDate()));
    }

    private boolean samePlan(PlannedTask p) {
        return Objects.equals(areaId, p.areaId())
                && Objects.equals(cycleStartDate, p.cycleStartDate())
                && Objects.equals(cycleEndDate, p.cycleEndDate())
                && Objects.equals(baseDate, p.baseDate())
                && Objects.equals(offsetDays, p.offsetDays())
                && Objects.equals(calculatedDate, p.calculatedDate())
                && Objects.equals(dueDate, p.dueDate())
                && Objects.equals(shiftReason, p.shiftReason())
                && requiresLeaderCheck == p.requiresLeaderCheck();
    }

    private void copyPlan(PlannedTask p) {
        this.areaId = p.areaId();
        if (areaId != null) {
            this.ownerId = null;   // 템플릿에 영역이 생기면 공통 업무가 아님
        }
        this.cycleStartDate = p.cycleStartDate();
        this.cycleEndDate = p.cycleEndDate();
        this.baseDate = p.baseDate();
        this.offsetDays = p.offsetDays();
        this.calculatedDate = p.calculatedDate();
        this.dueDate = p.dueDate();
        this.shiftReason = p.shiftReason();
        this.requiresLeaderCheck = p.requiresLeaderCheck();
    }

    /** 마감일이 바뀌면 마감 임박 알림을 다시 보낼 수 있게 한다 */
    private void resetAlertIfDueChanges(PlannedTask p, OffsetDateTime now) {
        if (!Objects.equals(dueDate, p.dueDate())) {
            this.alertResetAt = now;
        }
    }

    private void requireTodo() {
        if (!isTodo()) {
            throw new IllegalStateException("미완료 할 일만 다시 계산할 수 있습니다 (할 일 " + id + ", " + status + ")");
        }
    }
}
