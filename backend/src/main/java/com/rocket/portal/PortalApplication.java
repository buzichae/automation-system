package com.rocket.portal;

import com.rocket.portal.seed.SeedCommandRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class PortalApplication {

	public static void main(String[] args) {
		// 시드 명령(--seed, --seed-reset)은 웹 서버 없이 실행하고 끝나면 종료한다
		if (SeedCommandRunner.isSeedCommand(args)) {
			SpringApplication app = new SpringApplication(PortalApplication.class);
			app.setWebApplicationType(WebApplicationType.NONE);
			System.exit(SpringApplication.exit(app.run(args)));
		}
		SpringApplication.run(PortalApplication.class, args);
	}

}
