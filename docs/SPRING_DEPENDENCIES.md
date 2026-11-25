# Spring 백엔드 의존성 라이선스

Spring 백엔드(`backend/`, `bootJar` 실행 파일)에 들어가는 라이브러리와 라이선스입니다. 기존 FastAPI 포털의 목록은 [PORTAL_DEPENDENCIES.md](PORTAL_DEPENDENCIES.md), NLP 는 `nlp/LICENSES.md` 를 봅니다.

- 기준: `backend/build.gradle` 의 `runtimeClasspath` (Spring Boot 4.1.2, 2026-11-24 확인)
- 라이선스는 각 라이브러리의 Maven POM `<licenses>` (없으면 부모 POM) 에서 읽었습니다
- 테스트 전용(JUnit, Testcontainers 등)과 컴파일 때만 쓰는 Lombok(MIT, 1.18.48)은 실행 파일에 들어가지 않아 표에서 뺐습니다

## 직접 추가한 의존성

| 라이브러리 | 버전 | 라이선스 | 용도 |
|---|---|---|---|
| `org.flywaydb:flyway-database-postgresql` | 12.4.0 | Apache-2.0 | Flyway PostgreSQL 지원 |
| `org.postgresql:postgresql` | 42.7.14 | BSD-2-Clause | PostgreSQL 드라이버 |
| `org.springframework.boot:spring-boot-starter-data-jpa` | 4.1.2 | Apache-2.0 | DB 접근(JPA·Hibernate) |
| `org.springframework.boot:spring-boot-starter-flyway` | 4.1.2 | Apache-2.0 | DB 마이그레이션 |
| `org.springframework.boot:spring-boot-starter-security` | 4.1.2 | Apache-2.0 | 로그인·권한·CSRF |
| `org.springframework.boot:spring-boot-starter-session-jdbc` | 4.1.2 | Apache-2.0 | DB 세션 저장 |
| `org.springframework.boot:spring-boot-starter-validation` | 4.1.2 | Apache-2.0 | 요청 값 검증 |
| `org.springframework.boot:spring-boot-starter-webmvc` | 4.1.2 | Apache-2.0 | REST API 서버 |

## 라이선스별 개수 (전이 의존성 포함 94개)

| 라이선스 | 개수 |
|---|---|
| Apache-2.0 | 76 |
| EDL-1.0 (BSD-3-Clause 형식) | 7 |
| MIT | 3 |
| EPL-2.0 또는 LGPL-2.1 (둘 중 선택) | 2 |
| EPL-2.0 또는 GPL-2.0 with Classpath Exception | 2 |
| EPL-2.0 또는 EDL-1.0 | 1 |
| BSD-3-Clause | 1 |
| EPL-2.0 | 1 |
| BSD-2-Clause | 1 |

모두 상용·사내 배포가 가능한 라이선스입니다. 배포할 때 지킬 것:

- Apache-2.0: 라이브러리 jar 안의 `LICENSE`·`NOTICE` 를 지우지 않습니다 (`bootJar` 는 그대로 담음)
- EPL-2.0 / LGPL-2.1 (Logback): 수정하지 않고 그대로 쓰므로 소스 공개 의무가 없습니다. 라이브러리 자체를 고치면 그 부분은 공개해야 합니다
- GPL-2.0 with Classpath Exception (Jakarta API 일부): Classpath Exception 이라 함께 묶어 배포해도 우리 코드에 GPL 이 적용되지 않습니다

※ `spring-session-core`·`spring-session-jdbc` 4.1.1 은 POM 에 「Broadcom Foundation License」로 적혀 있지만, jar 안의 `META-INF/LICENSE.txt` 는 Apache License 2.0 이라 그것을 따랐습니다.

## 전체 목록

| 그룹 | 이름 | 버전 | 라이선스 |
|---|---|---|---|
| ch.qos.logback | logback-classic | 1.5.38 | EPL-2.0 또는 LGPL-2.1 (둘 중 선택) |
| ch.qos.logback | logback-core | 1.5.38 | EPL-2.0 또는 LGPL-2.1 (둘 중 선택) |
| com.fasterxml.jackson.core | jackson-annotations | 2.21 | Apache-2.0 |
| com.fasterxml | classmate | 1.7.3 | Apache-2.0 |
| com.sun.istack | istack-commons-runtime | 4.1.2 | EDL-1.0 (BSD-3-Clause 형식) |
| com.zaxxer | HikariCP | 7.0.2 | Apache-2.0 |
| commons-logging | commons-logging | 1.3.6 | Apache-2.0 |
| io.micrometer | micrometer-commons | 1.17.2 | Apache-2.0 |
| io.micrometer | micrometer-observation | 1.17.2 | Apache-2.0 |
| jakarta.activation | jakarta.activation-api | 2.1.4 | EDL-1.0 (BSD-3-Clause 형식) |
| jakarta.annotation | jakarta.annotation-api | 3.0.0 | EPL-2.0 또는 GPL-2.0 with Classpath Exception |
| jakarta.inject | jakarta.inject-api | 2.0.1 | Apache-2.0 |
| jakarta.persistence | jakarta.persistence-api | 3.2.0 | EPL-2.0 또는 EDL-1.0 |
| jakarta.transaction | jakarta.transaction-api | 2.0.1 | EPL-2.0 또는 GPL-2.0 with Classpath Exception |
| jakarta.validation | jakarta.validation-api | 3.1.1 | Apache-2.0 |
| jakarta.xml.bind | jakarta.xml.bind-api | 4.0.5 | EDL-1.0 (BSD-3-Clause 형식) |
| net.bytebuddy | byte-buddy | 1.18.15 | Apache-2.0 |
| org.antlr | antlr4-runtime | 4.13.2 | BSD-3-Clause |
| org.apache.logging.log4j | log4j-api | 2.25.5 | Apache-2.0 |
| org.apache.logging.log4j | log4j-to-slf4j | 2.25.5 | Apache-2.0 |
| org.apache.tomcat.embed | tomcat-embed-core | 11.0.27 | Apache-2.0 |
| org.apache.tomcat.embed | tomcat-embed-el | 11.0.27 | Apache-2.0 |
| org.apache.tomcat.embed | tomcat-embed-websocket | 11.0.27 | Apache-2.0 |
| org.aspectj | aspectjweaver | 1.9.25.1 | EPL-2.0 |
| org.checkerframework | checker-qual | 3.55.1 | MIT |
| org.eclipse.angus | angus-activation | 2.0.3 | EDL-1.0 (BSD-3-Clause 형식) |
| org.flywaydb | flyway-core | 12.4.0 | Apache-2.0 |
| org.flywaydb | flyway-database-postgresql | 12.4.0 | Apache-2.0 |
| org.glassfish.jaxb | jaxb-core | 4.0.9 | EDL-1.0 (BSD-3-Clause 형식) |
| org.glassfish.jaxb | jaxb-runtime | 4.0.9 | EDL-1.0 (BSD-3-Clause 형식) |
| org.glassfish.jaxb | txw2 | 4.0.9 | EDL-1.0 (BSD-3-Clause 형식) |
| org.hibernate.models | hibernate-models | 1.1.2 | Apache-2.0 |
| org.hibernate.orm | hibernate-core | 7.4.13.Final | Apache-2.0 |
| org.hibernate.validator | hibernate-validator | 9.1.5.Final | Apache-2.0 |
| org.jboss.logging | jboss-logging | 3.6.3.Final | Apache-2.0 |
| org.jspecify | jspecify | 1.0.1 | Apache-2.0 |
| org.postgresql | postgresql | 42.7.14 | BSD-2-Clause |
| org.slf4j | jul-to-slf4j | 2.0.20 | MIT |
| org.slf4j | slf4j-api | 2.0.20 | MIT |
| org.springframework.boot | spring-boot | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-autoconfigure | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-data-commons | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-data-jpa | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-flyway | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-hibernate | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-http-converter | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-jackson | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-jdbc | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-jpa | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-persistence | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-security | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-servlet | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-session | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-session-jdbc | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-sql | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-data-jpa | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-flyway | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-jackson | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-jdbc | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-logging | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-security | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-session-jdbc | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-tomcat | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-tomcat-runtime | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-validation | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-webmvc | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-tomcat | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-transaction | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-validation | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-web-server | 4.1.2 | Apache-2.0 |
| org.springframework.boot | spring-boot-webmvc | 4.1.2 | Apache-2.0 |
| org.springframework.data | spring-data-commons | 4.1.2 | Apache-2.0 |
| org.springframework.data | spring-data-jpa | 4.1.2 | Apache-2.0 |
| org.springframework.security | spring-security-config | 7.1.2 | Apache-2.0 |
| org.springframework.security | spring-security-core | 7.1.2 | Apache-2.0 |
| org.springframework.security | spring-security-crypto | 7.1.2 | Apache-2.0 |
| org.springframework.security | spring-security-web | 7.1.2 | Apache-2.0 |
| org.springframework.session | spring-session-core | 4.1.1 | Apache-2.0 ※ |
| org.springframework.session | spring-session-jdbc | 4.1.1 | Apache-2.0 ※ |
| org.springframework | spring-aop | 7.0.10 | Apache-2.0 |
| org.springframework | spring-aspects | 7.0.10 | Apache-2.0 |
| org.springframework | spring-beans | 7.0.10 | Apache-2.0 |
| org.springframework | spring-context | 7.0.10 | Apache-2.0 |
| org.springframework | spring-core | 7.0.10 | Apache-2.0 |
| org.springframework | spring-expression | 7.0.10 | Apache-2.0 |
| org.springframework | spring-jdbc | 7.0.10 | Apache-2.0 |
| org.springframework | spring-orm | 7.0.10 | Apache-2.0 |
| org.springframework | spring-tx | 7.0.10 | Apache-2.0 |
| org.springframework | spring-web | 7.0.10 | Apache-2.0 |
| org.springframework | spring-webmvc | 7.0.10 | Apache-2.0 |
| org.yaml | snakeyaml | 2.6 | Apache-2.0 |
| tools.jackson.core | jackson-core | 3.1.7 | Apache-2.0 |
| tools.jackson.core | jackson-databind | 3.1.7 | Apache-2.0 |
