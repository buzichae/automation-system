package com.rocket.portal;

import com.rocket.portal.seed.SeedCommandRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// 로그인은 auth/ 에서 직접 처리하므로 Spring 기본 사용자(자동 생성 비밀번호)는 만들지 않는다
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class PortalApplication {

	public static void main(String[] args) {
		// 시드 명령(--seed, --seed-reset, --seed-large)은 웹 서버 없이 실행하고 끝나면 종료한다
		if (SeedCommandRunner.isSeedCommand(args)) {
			SpringApplication app = new SpringApplication(PortalApplication.class);
			app.setWebApplicationType(WebApplicationType.NONE);
			System.exit(SpringApplication.exit(app.run(args)));
		}
		SpringApplication.run(PortalApplication.class, args);
	}

}
