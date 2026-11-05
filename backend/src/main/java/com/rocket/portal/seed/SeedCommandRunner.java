package com.rocket.portal.seed;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * 시드 명령 처리. 실행 인자가 있을 때만 동작하고, 일반 실행(인자 없음)에서는 아무것도 하지 않는다.
 *
 * <pre>
 * ./gradlew seed          예시 데이터 넣기       (= bootRun --args='--seed')
 * ./gradlew seedReset     예시 데이터 지우기     (= bootRun --args='--seed-reset')
 * --seed-reset --seed     지우고 다시 넣기 (항상 지우기 먼저)
 * </pre>
 *
 * 시드 명령일 때는 웹 서버를 띄우지 않고 작업 후 종료한다 → PortalApplication#main
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeedCommandRunner implements ApplicationRunner {

    public static final String SEED = "seed";
    public static final String SEED_RESET = "seed-reset";

    private final DummyDataSeeder seeder;
    private final SeedResetService resetService;

    /** main 에서 웹 서버 없이 실행할지 판단할 때 쓴다 */
    public static boolean isSeedCommand(String[] args) {
        return Arrays.stream(args).anyMatch(a -> a.equals("--" + SEED) || a.equals("--" + SEED_RESET));
    }

    @Override
    public void run(ApplicationArguments args) {
        if (args.containsOption(SEED_RESET)) {
            resetService.reset();
        }
        if (args.containsOption(SEED)) {
            seeder.seed().forEach((table, count) -> log.info("  {} : {}", table, count));
        }
    }
}
