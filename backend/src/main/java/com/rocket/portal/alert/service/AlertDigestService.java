package com.rocket.portal.alert.service;

import com.rocket.portal.alert.sender.AlertSendException;
import com.rocket.portal.alert.sender.AlertSender;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.CurrentUserLoader;
import com.rocket.portal.task.service.AlertTaskReader;
import com.rocket.portal.task.service.AlertTaskReader.AlertTask;
import com.rocket.portal.task.service.AlertTaskReader.Digest;
import com.rocket.portal.task.service.TaskStatusCalculator;
import com.rocket.portal.task.service.TaskStatusService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Types;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 하루 1회 메신저 알림 (PROJECT_OVERVIEW 4.10, 질의응답 24·30번, 운영 측 답변 11/16·11/17). 받는 사람마다 한 통으로 묶어 보낸다.
 * <pre>
 * 받는 사람   활성 사용자 중 역할이 있는 사람. 무엇을 받는지는 {@link AlertTaskReader}
 *            (담당자 내 할 일 · 리더 요약 · 관리자 전체 요약 · 확인 필요)
 * 기한 지남   매 영업일
 * 마감 임박   매 영업일 (11/17 답변: 첫날 한 번으로 끝내면 시급성을 놓칠 수 있음).
 *            alert.due-soon-daily=false 면 예전처럼 할 일마다 한 번 (마감일이 바뀌거나 완료된 적이 있으면(task.alert_reset_at)
 *            그 전 알림은 안 친다 → 다시 임박이 되면 한 번 더)
 * 7일 안     담당자 내 할 일에만, 매 영업일 (11/17 답변: 따로 알리지 않고 하루 1회 목록에만)
 * 확인 필요   할 일마다 한 번 (11/16 답변). 해결하려면 완료를 취소하고 다시 완료하므로, 마지막 완료(task.completed_at) 뒤에
 *            보낸 것만 친다 → 다시 완료한 뒤 또 어긋나면 한 번 더. 매일 다시 보내지 않는 것은 해결 표시 API 가 없어 끝없이 가지 않게
 * 같은 날     이미 보낸 줄은 다시 안 보냄 (서버를 다시 켜도, 실패 뒤 다시 돌려도)
 * 상시 업무·완료는 보내지 않음. 장비가 꺼져 있던 날은 몰아 보내지 않고 켜진 날 한 번 (11/17 답변, AlertJobRunner)
 * </pre>
 * 보낼 줄을 alert 표에 PENDING 으로 먼저 넣고, 보낸 뒤 SUCCESS · FAIL 로 바꾼다.
 * 유니크 (task, stage, recipient, alert_date, channel) 로 같은 알림이 두 번 가지 않게 한다. 실패한 줄은 같은 날 다시 돌리면 다시 보낸다.
 */
@Slf4j
@Service
public class AlertDigestService {

    private final JdbcClient jdbc;
    private final CurrentUserLoader userLoader;
    private final AlertTaskReader taskReader;
    private final TaskStatusService statusService;
    private final AlertSender sender;
    private final Clock clock;
    private final boolean dueSoonDaily;

    public AlertDigestService(JdbcClient jdbc, CurrentUserLoader userLoader, AlertTaskReader taskReader,
                              TaskStatusService statusService, AlertSender sender, Clock clock,
                              @Value("${alert.due-soon-daily:true}") boolean dueSoonDaily) {
        this.jdbc = jdbc;
        this.userLoader = userLoader;
        this.taskReader = taskReader;
        this.statusService = statusService;
        this.sender = sender;
        this.clock = clock;
        this.dueSoonDaily = dueSoonDaily;
    }

    /**
     * @param recipients 보낼 할 일이 있던 사람 수
     * @param failed     그중 발송에 실패한 사람 수
     * @param tasks      보낸(보내려 한) 알림 줄 수 (할 일 × 단계 × 받는 사람)
     * @param error      첫 실패 이유 (없으면 null)
     */
    public record Result(int recipients, int failed, int tasks, String error) {

        public boolean success() {
            return failed == 0 && error == null;
        }

        public String message() {
            if (error != null && recipients == 0) {
                return error;
            }
            String base = "받는 사람 " + recipients + "명 · 알림 " + tasks + "건";
            return failed == 0 ? base : base + " · 실패 " + failed + "명 (" + error + ")";
        }
    }

    /** today 기준으로 한 번 보낸다. 웹훅이 없으면 아무것도 넣지 않고 실패 결과 */
    public Result run(LocalDate today) {
        if (!sender.isConfigured()) {
            return new Result(0, 0, 0, "알림 웹훅 주소가 설정되지 않았습니다.");
        }
        String channel = sender.channel().name();
        TaskStatusCalculator calculator = statusService.calculator(today);
        List<Recipient> recipients = jdbc.sql("""
                        SELECT u.id, u.name FROM app_user u
                         WHERE u.status = 'ACTIVE' AND EXISTS (SELECT 1 FROM user_role r WHERE r.user_id = u.id)
                         ORDER BY u.id""")
                .query((rs, n) -> new Recipient(rs.getLong("id"), rs.getString("name")))
                .list();

        int sentTo = 0, failed = 0, lines = 0;
        String firstError = null;
        for (Recipient r : recipients) {
            CurrentUser user = userLoader.load(r.id()).orElse(null);
            if (user == null) {
                continue;
            }
            Digest digest = unsent(r.id(), today, channel, taskReader.read(user, calculator));
            if (digest.isEmpty()) {
                continue;
            }
            List<AlertTask> rows = digest.rows();
            sentTo++;
            lines += rows.size();
            String error = deliver(r, today, channel, digest, rows);
            if (error != null) {
                failed++;
                firstError = firstError == null ? error : firstError;
            }
        }
        return new Result(sentTo, failed, lines, firstError);
    }

    /** 이미 보낸 줄을 뺀다: 오늘 보낸 것, (한 번만 모드의) 전에 보낸 임박, 마지막 완료 뒤에 보낸 확인 필요 */
    private Digest unsent(long recipientId, LocalDate today, String channel, Digest digest) {
        if (digest.isEmpty()) {
            return digest;
        }
        Set<String> sentToday = new HashSet<>(jdbc.sql("""
                        SELECT task_id || ':' || stage FROM alert
                         WHERE recipient_id = :r AND alert_date = :d AND channel = :ch AND result = 'SUCCESS'""")
                .param("r", recipientId).param("d", today).param("ch", channel).query(String.class).list());
        Set<Long> dueSoonSent = dueSoonDaily ? Set.of() : new HashSet<>(jdbc.sql("""
                        SELECT a.task_id FROM alert a JOIN task t ON t.id = a.task_id
                         WHERE a.recipient_id = :r AND a.stage = 'DUE_SOON' AND a.channel = :ch AND a.result = 'SUCCESS'
                           AND (t.alert_reset_at IS NULL OR a.sent_at > t.alert_reset_at)""")
                .param("r", recipientId).param("ch", channel).query(Long.class).list());
        Set<Long> attentionSent = new HashSet<>(jdbc.sql("""
                        SELECT a.task_id FROM alert a JOIN task t ON t.id = a.task_id
                         WHERE a.recipient_id = :r AND a.stage = 'NEEDS_ATTENTION' AND a.channel = :ch AND a.result = 'SUCCESS'
                           AND (t.completed_at IS NULL OR a.sent_at > t.completed_at)""")
                .param("r", recipientId).param("ch", channel).query(Long.class).list());
        return digest.filter(t -> !sentToday.contains(t.taskId() + ":" + t.stage())
                && !switch (t.stage()) {
                    case DUE_SOON -> dueSoonSent.contains(t.taskId());
                    case NEEDS_ATTENTION -> attentionSent.contains(t.taskId());
                    case OVERDUE, DUE_WEEK -> false;
                });
    }

    /** 한 사람에게 한 통. 성공하면 null, 실패하면 이유 */
    private String deliver(Recipient r, LocalDate today, String channel, Digest digest, List<AlertTask> rows) {
        for (AlertTask t : rows) {
            jdbc.sql("""
                            INSERT INTO alert (task_id, stage, recipient_id, alert_date, channel, result)
                            VALUES (:t, :stage, :r, :d, :ch, 'PENDING')
                            ON CONFLICT (task_id, stage, recipient_id, alert_date, channel)
                            DO UPDATE SET result = 'PENDING', sent_at = NULL, error_message = NULL""")
                    .param("t", t.taskId()).param("stage", t.stage().name()).param("r", r.id())
                    .param("d", today).param("ch", channel).update();
        }
        String error = null;
        try {
            sender.send(AlertMessageFormatter.digest(today, r.name(), digest));
        } catch (AlertSendException e) {
            error = e.getMessage();
            log.warn("알림 발송 실패: 받는 사람 {} ({}건)", r.id(), rows.size());
        }
        jdbc.sql("""
                        UPDATE alert SET result = :result, sent_at = :now, error_message = :error
                         WHERE recipient_id = :r AND alert_date = :d AND channel = :ch AND result = 'PENDING'
                           AND task_id IN (:ids)""")
                .param("result", error == null ? "SUCCESS" : "FAIL")
                .param("now", error == null ? OffsetDateTime.now(clock) : null, Types.TIMESTAMP_WITH_TIMEZONE)
                .param("error", error)
                .param("r", r.id()).param("d", today).param("ch", channel)
                .param("ids", rows.stream().map(AlertTask::taskId).distinct().toList())
                .update();
        return error;
    }

    private record Recipient(long id, String name) {
    }
}
