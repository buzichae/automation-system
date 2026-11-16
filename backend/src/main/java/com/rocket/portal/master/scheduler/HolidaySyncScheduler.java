package com.rocket.portal.master.scheduler;

import com.rocket.portal.master.service.HolidaySyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 1시간마다 공휴일 자동 갱신할 때인지 확인한다 ({@link HolidaySyncService#runIfDue()}: 성공 뒤 하루, 실패 뒤 1시간).
 * 서버가 켜지고 1분 뒤 첫 확인. holiday.sync.enabled=false 면 돌지 않는다 (테스트는 끔). 키가 없으면 확인만 하고 넘어간다.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "holiday.sync.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class HolidaySyncScheduler {

    private final HolidaySyncService syncService;

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    public void tick() {
        syncService.runIfDue();
    }
}
