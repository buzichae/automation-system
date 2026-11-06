package com.rocket.portal.common.time;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * 현재 시각은 이 Clock 으로만 얻는다 (LocalDate.now(clock)). 테스트에서는 고정 Clock 으로 바꾼다.
 * 모든 날짜·시각은 KST.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @Bean
    public Clock clock() {
        return Clock.system(KST);
    }
}
