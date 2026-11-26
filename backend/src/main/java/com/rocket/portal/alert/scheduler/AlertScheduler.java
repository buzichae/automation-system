package com.rocket.portal.alert.scheduler;

import com.rocket.portal.alert.service.AlertJobRunner;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 1분마다 알림 작업을 보낼 때인지 확인한다 ({@link AlertJobRunner}). 서버가 켜지고 30초 뒤 첫 확인 → 놓친 실행 재실행.
 * alert.scheduler.enabled=false 면 돌지 않는다 (테스트는 끔).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "alert.scheduler.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class AlertScheduler {

    private final AlertJobRunner runner;

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT1M")
    public void tick() {
        runner.runIfDue();
    }
}
