# CLAUDE.md

이 문서는 Claude Code(및 다른 AI 코딩 어시스턴트)가 **IT Lab AX 교육 운영 업무관리 포털 — 백엔드(Spring)** 에서 작업할 때 가장 먼저 읽는 가이드입니다.
업무 규칙의 상세 근거는 아래 「기준 문서」를 따르고, 이 문서는 **코드를 어떻게 쓰는지**를 정합니다.

## 기준 문서 (자료끼리 다르면 위에 있는 것이 이김)

1. **운영 측 질의응답** — 가장 최신 기준. 최신 정리본: `로켓단_질의응답_공유본_1105.html`(11월 5일, 같은 주제는 최신 답으로 합쳐짐). 정리본 뒤에 받은 **운영 측 추가 답변**도 여기에 들어가며, 명세서와 다르면 언제나 추가 답변이 이긴다 (확인 필요로 남기지 않고 바로 따른다)
2. **팀 API 명세서 v4** (`명세서v4/README.md`, `01-auth.md` ~ `08-admin-system.md`) — 엔드포인트, 요청/응답, 에러 코드. 물어보기·문서(04·07)는 NLP에 구현된 API 그대로(snake_case)
3. **노션 명세서** — 기능 목록(F01~F38), 업무 규칙, 공통 테스트 세트(R/M/C/P)
4. **공용 더미 팩** — 시드 데이터와 CSV 열 형식 (열 이름·값 형식은 바꾸지 않음)
5. **프로젝트 개요** `PROJECT_OVERVIEW.md` — 위 자료를 백엔드 기준으로 요약한 문서

> 명세서에 없는 동작을 새로 만들어야 하면 **임의로 정하지 말고 사람에게 물어보고, 정한 곳에는 `// 명세서에 없어 정함: ...` 주석으로 이유를 남길 것.**
> API를 구현할 때는 반드시 해당 명세서 파일을 열어 요청/응답 필드와 에러 코드를 그대로 따를 것.

## 프로젝트 개요

교육 과정을 등록하면 해야 할 일이 **마감일과 함께 자동으로 생기는** 업무관리 포털입니다.
역할은 담당자(`ASSIGNEE`), 리더(`LEADER`), 관리자(`ADMIN`) 3개입니다. 열람 전용 역할은 만들지 않습니다.

끊김 없이 이어져야 하는 핵심 흐름:

```
과정 등록(직접/CSV) → 할 일 생성(템플릿 + 영업일 마감) → 완료 체크(+메모) → 리더 확인 → 알림(기한 지남·임박)
```

클라이언트가 확인하는 것: **마감 계산이 정확하고 당긴 사유가 보이는가 / 기록이 지워지지 않는가 / 권한 우회가 불가능한가(서버에서 막기) / 운영 Mac에서 `docker compose up` 한 번에 실행되는가.**

## 저장소 구성 (모노레포)

```
ax-portal-team2/
├── backend/          # ← 이 문서의 범위. Spring Boot 백엔드
│   ├── src/main/java/com/rocket/portal/
│   ├── src/main/resources/db/migration/   # Flyway (V1__init_schema.sql)
│   ├── portal_backend/, run.py, requirements*.txt, tests/  
│   └── seed/         # FastAPI용 시드(dev_users.json 등)
├── frontend/         # React + TypeScript + Tailwind (프론트 담당)
├── nlp/              # 물어보기·문서 추출 Python 서비스 (NLP 담당)
├── infra/, scripts/  # 백업·디스크 알림 등 운영 스크립트 (클라우드 담당)
├── compose.yaml      # Spring 운영 구성 include: db + spring + nlp + frontend
├── compose.fastapi.yaml # 기존 FastAPI: db(pgvector) + nlp + portal (명시 선택)
└── .github/workflows # CI (현재 frontend·nlp·compose만, backend 잡 없음)
```

- 백엔드 작업은 `backend/` 안의 Spring 코드(`build.gradle`, `src/`)에 한정합니다. **다른 담당 영역(frontend, nlp, infra, FastAPI 코드)은 요청받지 않으면 수정하지 않습니다.**
- 다른 영역을 바꿔야 하는 상황이면 어떤 파일을 왜 바꿔야 하는지 먼저 알려 주세요.

## 기술 스택

- **언어**: Java 21 (Gradle Toolchain 고정)
- **프레임워크**: Spring Boot **4.1.2** 
- **빌드 도구**: Gradle (Groovy DSL, `build.gradle`), 프로젝트명 `portal`, 그룹 `com.rocket`
- **데이터 접근**: Spring Data JPA (Hibernate), `ddl-auto: validate`, `open-in-view: false`
- **DB**: PostgreSQL 16 + pgvector (Docker 이미지 `pgvector/pgvector:pg16`, 일반 postgres 이미지 사용 금지)
  - 로컬·테스트·운영 모두 PostgreSQL. **H2를 쓰지 않음** (pgvector, 부분 유니크 인덱스, JSONB, `TIMESTAMPTZ` 때문에 호환 안 됨)
- **스키마 관리**: Flyway (`spring-boot-starter-flyway`, `flyway-database-postgresql`)
- **검증**: Spring Validation (`jakarta.validation`)
- **보일러플레이트 축소**: Lombok
- **테스트**: JUnit 5, `spring-boot-starter-*-test`
- **보안**: Spring Security 7 (세션 + CSRF), Spring Session JDBC
- **DB 테스트**: Testcontainers (`pgvector/pgvector:pg16`, Docker 필요)
- **적용하지 않은 것**: springdoc-openapi(자동 API 문서, 관리자만 열람). 대신 코드와 대조한 정리본 `docs/SPRING_API.md`를 씀 (보안 점검 S15 보완 필요). 추가하면 아래 보안 규칙대로 관리자만 열람
- **외부 연동**: NLP 서비스(HTTP, `AI_SERVER_URL`), 공공데이터포털 특일 API, Discord Webhook(해커톤) → Slack(운영)
- **유료 외부 AI API 금지**

## 패키지 구조

**도메인형(Domain-by-Feature)** 으로 구성하고, 각 도메인 아래에 `controller / service / repository / entity / dto` 서브패키지를 둡니다.

```
com.rocket.portal
├── PortalApplication.java
├── common/        # config, exception(ErrorCode, BusinessException, GlobalExceptionHandler),
│                  # response(PageResponse 등), time(Clock, KST), audit(감사 로그)
├── auth/          # 로그인(AuthProvider 인터페이스 → TestAuthProvider, 나중에 GoogleAuthProvider), 세션, 현재 사용자
├── security/      # ScopeService(리더 범위 합집합), 권한 검사, 서비스 토큰 필터
├── master/        # business, area, org_unit, document_type, holiday, setting
├── user/          # app_user, user_role, user_area, 가입 승인
├── course/        # course, course_area_manager, 일정 변경, 삭제·보관·복원
├── template/      # task_template, task_template_offset
├── task/          # 할 일 생성·재계산, 상태 계산, 완료·취소·확인·메모, completion_log
├── schedule/      # BusinessDayCalculator, MonthlyCycleCalculator, LengthTypeCalculator — 순수 클래스
├── importer/      # CSV 파싱(BOM 제거, 열 이름 기반), 미리보기, 적용, 설정 내보내기·가져오기
├── alert/         # 다이제스트, AlertSender(Discord/Slack), 스케줄러, 놓친 실행 재실행
├── document/      # 업로드, 파일 저장, 추출 요청, 뷰어(Range)
├── ask/           # 물어보기, 의도·예시·Q&A, 답 없음, 질문 기록, 개인정보 마스킹
├── integration/   # 연동 API, api_client, api_call_log
├── admin/         # 감사 로그 조회, 설정
└── seed/          # 예시 데이터 넣기·지우기 (DummyDataSeeder, SeedResetService, SeedCommandRunner)
```

- 새 도메인을 만들 때는 위 패키지 중 맞는 곳에 `controller/service/repository/entity/dto` 구조로 추가하세요.
- `schedule/`의 계산기는 **DB·Spring 의존 없는 순수 클래스**(일반 `final class` + 정적/인스턴스 메서드)로 만듭니다. 공휴일 목록은 인자로 받습니다.

리소스 구조:
```
src/main/resources/
├── application.yaml          # 환경변수 기반 설정 (.env, ../.env 를 optional import)
└── db/migration/
    └── V1__init_schema.sql   # 32개 테이블. 적용 후 수정 금지 → V2__..., V3__... 로 추가
```

## Database Schema

- 메인 스키마: `src/main/resources/db/migration/V1__init_schema.sql` (원본: dbdiagram 내보내기 `ax-likelion-team2.sql`)
- 엔티티·쿼리를 작성할 때는 **항상 이 파일의 테이블·컬럼·제약을 확인**하세요. `ddl-auto: validate`라서 엔티티와 스키마가 다르면 앱이 뜨지 않습니다.
- 스키마는 **Flyway로만** 변경합니다. **이미 적용된 마이그레이션 파일은 수정하지 말고** 새 버전 파일을 추가하세요.
- 테이블·컬럼은 스네이크 케이스. ID는 `BIGINT GENERATED BY DEFAULT AS IDENTITY`, 시각은 `TIMESTAMPTZ`(`OffsetDateTime`), 날짜만 필요한 값은 `DATE`(`LocalDate`).
- 코드 값은 영문 대문자 문자열 + CHECK 제약. 새 값을 추가하면 CHECK 제약도 마이그레이션으로 바꿔야 합니다.
- 꼭 기억할 제약:
  - `task (course_id, template_id, cycle_no) WHERE status <> 'OBSOLETE'` 부분 유니크 → 같은 CSV를 두 번 가져와도 중복 0건
  - `alert (task_id, stage, recipient_id, alert_date, channel)` 유니크 → 같은 알림 두 번 금지
  - `completion_log → task`는 CASCADE 없음 → 처리 기록이 있는 과정은 실제 삭제 불가(보관 처리)
  - `setting`은 단일 행
  - 임베딩 `VECTOR(768)` 차원은 NLP 모델과 맞춰야 함
- 예시(시드) 데이터는 **마이그레이션에 넣지 않습니다.** 별도 시드 명령으로만 넣고, 한 명령으로 시드만 지울 수 있어야 합니다.
  - 시드 파일: 저장소 루트 `seed/` (공용 더미 팩 그대로, 경로는 `SEED_PATH`). 열 이름·값 형식은 바꾸지 않습니다.
  - 명령: `./gradlew seed`(넣기, DB가 비어 있어야 함) / `./gradlew seedReset`(업무 테이블 전체 비우기, 개발·시연 전용) / `./gradlew reseed`
  - 1차로 목록·사용자·역할·공휴일·설정·문서(메타데이터)·템플릿·Q&A·의도가, 2차로 과정·과정 담당자·할 일·처리 기록이 들어갑니다(`CourseSeeder`).
  - 할 일은 `task/service/TaskGenerationService`(계산은 `schedule/TaskPlanner`)로 만듭니다. 과정 등록 API·CSV 가져오기도 같은 계산을 씁니다.
  - 처리 기록은 시각 순서대로 다시 재생해 `task` 캐시(status, completed_*, reviewed_*)를 맞춥니다. `actor_role`은 그 사람의 가장 높은 역할.
  - CSV 는 `common/csv/CsvReader`(BOM 제거, 열 이름으로 읽기)로 읽고, 한국어 값은 enum 의 `csvLabel`(`CsvLabeled`)로 바꿉니다.
  - **대용량 예시 데이터**(성능 시험용, `seed/LargeDataSeeder`): `./gradlew seedLarge`(기본 예시 데이터 위에 과정 300개·할 일 약 2만 건, `--seed-large=50`처럼 과정 수 변경) / `./gradlew reseedLarge`(지우고 기본 + 대용량). 과정은 외부 키 `L-0001`~, 이름 「대용량 과정 0001」(중립 이름), 할 일은 과정 등록과 같은 계산, 마감 지난 할 일 80% 완료·그중 리더 확인 대상 절반 확인(처리 기록 먼저, task 캐시를 맞춤). 과정마다 따로 커밋하므로 중간에 실패하면 `seedReset` 후 다시. 지우기는 `seedReset` 한 번
  - **성능 측정**: `./gradlew perfTest`(일반 `test`에서는 `@Tag("perf")`로 뺌)가 테스트용 DB에 대용량을 넣고 주요 API p95를 재서 `build/reports/perf/result.md`에 남김(MockMvc, 서버 처리 시간). 실제 HTTP 부하는 `backend/perf/k6-main-apis.js`(조회만, 띄워 둔 개발·시연 서버에)

## 핵심 업무 규칙 (테스트로 반드시 검증)

상세는 `PROJECT_OVERVIEW.md` 4~5장을 보세요. 구현할 때 특히 틀리기 쉬운 것만 적습니다.

- **마감 계산**: `계산일 = 기준일 + 오프셋(달력 일수)` → 토·일·공휴일(대체공휴일·회사 휴무일 포함)이면 영업일이 나올 때까지 **반복문으로** 하루씩 앞으로. `shiftReason`은 **계산일의** 사유(공휴일 이름 또는 "토요일"/"일요일"), 안 당겼으면 `null`.
- **월 주기**: 시작일부터 1개월 단위, 종료일 = 다음 달 같은 날의 하루 전(없으면 그 달 말일), 마지막 주기는 과정 종료일까지. **주기 자체는 당기지 않고** 그 주기 할 일의 마감만 당김.
- **길이 구분**: 시작~종료 **양 끝 포함** 180일 이상이면 `LONG`. 서버가 계산하고 CSV `length_type`은 무시.
- **상시 업무(`ALWAYS`)**: 과정별 1개, 마감 관련 컬럼 모두 NULL, complete/cancel/review는 `409 TASK_ALWAYS_OPEN`, 메모만 가능. 알림·진행률·집계에서 제외.
- **처리 기록은 삭제·수정하지 않음**(append only). `completion_log`가 원본이고 `task.completed_*`, `reviewed_*`는 캐시.
- **동시 완료**: 하나만 성공, 나머지 `409 TASK_ALREADY_DONE` (`task.version` `@Version` 또는 `UPDATE ... WHERE status='TODO'`).
- **취소 규칙**: 처리한 사람보다 한 단계 위 역할이 취소. 리더가 대신 한 완료인지는 마지막 COMPLETE 기록의 `actor_role`로 판단.
- **API `status`는 저장값이 아니라 계산값** (`AWAITING_REVIEW / DONE / ALWAYS / OVERDUE / DUE_SOON / DUE_WEEK / PLANNED`).
- **현재 날짜는 `Clock` 주입**. `LocalDate.now()`를 직접 부르지 말고 `LocalDate.now(clock)`. 모든 날짜·시각은 KST(`Asia/Seoul`).

### 운영 측 공통 테스트 세트

- R01~R11(마감), M01~M05(월 주기), C01~C05(일정 변경·가져오기), P01~P05(권한)를 **자동 테스트로 그대로** 넣습니다.
- **세트를 고쳐서 통과시키지 말 것.** 테스트가 실패하면 구현을 고칩니다.
- R/M 세트의 공휴일은 **2026-10-03, 2026-10-05, 2026-10-09, 2026-12-25, 2027-01-01** 5일만 주입합니다.
- 테스트 이름에 세트 번호를 넣어 통과율을 집계할 수 있게 합니다 (예: `@ParameterizedTest(name = "R{index} ...")` 또는 `@DisplayName("R03 연속 휴일 ...")`).

## 코딩 컨벤션

### 네이밍
- 패키지명은 소문자 단수(`course`, `task`, `importer`). 스네이크 케이스 패키지는 만들지 않습니다.
- 클래스명은 PascalCase **단수형**(`Course`, `CourseController`, `CourseService`). 엔티티명은 테이블명을 PascalCase로(`app_user` → `AppUser`, `course_area_manager` → `CourseAreaManager`).
- **중립 용어만 사용**(사업 1, 영역 1, 조직 단위 1). 실제 조직·업무 이름, 템플릿 항목명 같은 업무 내용을 코드·마이그레이션·문구에 넣지 않습니다(시드 파일에만).
- 영역 범위를 "감사" 등으로 부르지 않습니다.

### 엔티티(Entity)
- `@Entity` + `@Table(name = "...")`, 컬럼은 `@Column(name = "...")`로 스네이크 케이스 명시.
- `@Getter`만 사용(Setter 없음). 상태 변경은 의미 있는 도메인 메서드로(`task.complete(...)`, `course.archive(...)`).
- `@NoArgsConstructor(access = AccessLevel.PROTECTED)`.
- 생성은 정적 팩토리 메서드 `static Xxx create(...)` 또는 필요한 필드만 받는 `@Builder` 생성자.
- ID: `@GeneratedValue(strategy = GenerationType.IDENTITY)`.
- Enum 컬럼은 `@Enumerated(EnumType.STRING)`. CSV 한국어 값 변환이 필요한 enum은 `csvLabel` 필드를 둡니다.
- JSONB 컬럼은 `@JdbcTypeCode(SqlTypes.JSON)`.
- 연관관계는 기본 `FetchType.LAZY`.
- `created_at` 등 DB 기본값이 있는 컬럼은 스키마 DEFAULT를 따르고, 엔티티에서 같은 값을 중복으로 만들지 않습니다.
- `completion_log`, `audit_log` 엔티티에는 **수정·삭제 메서드를 만들지 않습니다.**

### DTO
- **record 우선**. 요청 DTO는 `XxxRequest`, 응답 DTO는 `XxxResponse`.
- JSON 이름은 camelCase, 날짜는 `"2026-11-13"`, 시각은 `"2026-11-13T09:30:00+09:00"`, **빈 값도 키를 빼지 않고 `null`**(`@JsonInclude(NON_NULL)` 쓰지 않음).
- 목록 응답은 `{ "items": [], "page": 1, "size": 20, "total": 134 }` (page는 1부터) 공통 `PageResponse`로.
- Bean Validation 어노테이션을 DTO 필드에 직접 붙입니다. 메시지는 한글로.
- 엔티티를 그대로 응답으로 내보내지 않습니다.

### Controller
- `@RestController` + `@RequestMapping("/api/...")` + `@RequiredArgsConstructor`(생성자 주입, 필드 주입 금지).
- **경로는 명세서 v4 그대로.** 경로를 새로 짓지 않습니다. 접두어 `BASE_PATH`(기본 `/portal`)는 `server.servlet.context-path`로 처리하고 컨트롤러에는 쓰지 않습니다.
- 요청 바디는 `@Valid @RequestBody`.
- 응답은 `ResponseEntity<T>`, 상태코드는 명세서대로 명시.
- 컨트롤러에서 권한을 판단하지 않습니다. 현재 사용자를 받아 서비스로 넘기기만 합니다.

### Service
- `@Service` + `@RequiredArgsConstructor`.
- 조회는 `@Transactional(readOnly = true)`, 변경은 `@Transactional`.
- **권한 검사는 서비스 계층의 공통 컴포넌트(`security/`)에서**, 목록 쿼리에도 범위 조건을 넣어 필터링합니다. 화면 숨김은 보안이 아닙니다.
- 감사 로그 대상 동작(완료, 취소, 확인, 배정 변경, 가입 승인, 콘텐츠 수정, 가져오기, 과정 삭제·복원, 질문 기록 삭제)은 같은 트랜잭션에서 `audit_log`에 남깁니다.

### 예외와 에러 응답
- 에러 응답 형식은 명세서 v4 공통 형식으로 통일합니다 (NLP 프록시 응답은 예외로 NLP 그대로):
  ```json
  { "error": { "code": "TASK_ALREADY_DONE", "message": "이미 완료된 할 일입니다.", "fields": [] } }
  ```
- `common/exception`에 **`ErrorCode` enum(HTTP 상태 + 코드 + 한글 메시지)** 과 `BusinessException(ErrorCode)`를 두고, `GlobalExceptionHandler`(`@RestControllerAdvice`)가 위 형식으로 변환합니다.
- 공통 코드: 400 `VALIDATION_FAILED`(필드 오류는 `fields`), 401 `UNAUTHENTICATED`, 403 `ACCOUNT_PENDING`, 403 `FORBIDDEN`, 403 `OUT_OF_SCOPE`, 500 `INTERNAL_ERROR`. 도메인 코드는 명세서 각 파일의 Errors 표를 따릅니다.
- 새 에러 코드가 필요하면 명세서에 있는지 먼저 찾고, 없으면 물어보고 `명세서에 없어 정함:` 주석으로 이유를 남깁니다.
- 500 응답에 스택 트레이스·SQL을 노출하지 않습니다.
- 브라우저가 먼저 연결을 끊어 응답을 못 쓴 경우(`ClientAbortException`·`AsyncRequestNotUsableException`, Spring `DisconnectedClientHelper`로 판별)는 오류가 아니므로 ERROR 대신 DEBUG 한 줄만 남기고 응답하지 않습니다(`GlobalExceptionHandler`).

### Repository
- `interface XxxRepository extends JpaRepository<Entity, Long>`.
- 메서드 이름 기반 쿼리(`findByXxx`, `existsByXxx`) 우선. 범위 필터·집계처럼 복잡한 조회는 `@Query`(JPQL 또는 native).
- 성능 목표(과정 300개·할 일 2만 건에서 주요 API 95%가 0.5초 이하)를 생각해 N+1을 피하고, 필요한 인덱스는 마이그레이션으로 추가합니다.

### 주석/문서화
- 한글 주석을 적극적으로 씁니다. 비즈니스 규칙의 근거는 질의응답 번호·공통 테스트 번호를 함께 남깁니다 (예: `// 질의응답 22번: 처리한 사람보다 한 단계 위 역할이 취소`).
- 줄바꿈은 LF가 기본입니다(`.gitattributes`: `*.sh`, `gradlew`는 LF, `*.bat`는 CRLF). 기존 파일을 수정할 때는 그 파일의 줄바꿈을 유지하세요.

## 인증/보안 구조

- 해커톤은 **시험용 로그인만**: `AUTH_MODE=test`, 이메일 + 공통 비밀번호 `TEST_LOGIN_PASSWORD` (`POST /api/auth/login`).
- 운영 측이 나중에 Google 로그인을 직접 붙이므로 **로그인 부분은 `auth/`의 `AuthProvider` 인터페이스 한 곳에 모아** 갈아 끼울 수 있게 만듭니다.
- 사람은 **서버 세션 + 세션 쿠키**(확정), 다른 시스템은 **Bearer 서비스 토큰**(`/api/integration/**`만). 사람 세션으로 연동 API 불가, 토큰으로 일반 API 불가.
  - 사람 로그인에 JWT·Authorization 헤더 방식을 쓰지 않습니다. 로그인 성공 시 서버 세션을 만들고 쿠키로 식별합니다.
  - 쿠키는 `HttpOnly`, `SameSite=Lax`, HTTPS(프록시 뒤 포함)에서는 `Secure`. 쿠키 경로는 `BASE_PATH`에 맞춥니다.
  - 로그인 시 세션 ID를 새로 발급(세션 고정 방지)하고, 로그아웃 시 세션을 무효화합니다.
  - 세션은 DB(`spring-session-jdbc`)에 저장하고, CSRF는 `CookieCsrfTokenRepository`(`XSRF-TOKEN` 쿠키 → `X-XSRF-TOKEN` 헤더)로 막습니다. 상세는 하단 「결정됨」 참고.
- 계정 상태:
  - 처음 보는 이메일로 로그인 → `PENDING` 계정 생성 후 200
  - `PENDING`은 `/api/me`와 로그아웃 외 모든 API에서 `403 ACCOUNT_PENDING`
  - `INACTIVE`는 로그인 거부 `403 ACCOUNT_INACTIVE`
- 리더 범위는 `user_role` 여러 줄의 **합집합**(`ORG_UNIT` / `AREA` / `ALL`). 전체 공개 조직(`org_unit.is_public`)은 모든 리더·관리자에게 보이고 확인까지 가능, 담당자에게는 안 보입니다(질의응답 10·15·17번).
- 리더 범위 표(질의응답 16번, 11월 4일 최종). 판정은 `security/TaskScopePolicy` 한 곳에 둡니다:
  | 할 일 (리더 소속: 조직 단위 1) | 조직 단위 리더(조직 단위 1) | 영역 리더(영역 2) |
  |---|---|---|
  | 조직 단위 1의 영역 2 | 보기·확인 | 보기·확인 |
  | 조직 단위 1의 다른 영역 | 보기·확인 | **보기만** |
  | 조직 단위 2의 영역 2 | 안 보임 | 보기·확인 |
  | 조직 단위 2의 다른 영역 | 안 보임 | 안 보임 |
  | 폐쇄된(전체 공개) 조직 | 보기·확인 | 보기·확인 |
  - 영역 리더의 「같은 조직」은 그 리더의 소속(`app_user.org_unit_id`) 기준
  - 「확인 필요 항목」의 해결 표시도 같은 기준 (영역 리더는 같은 조직 다른 영역은 보기만)
- 담당자 영역 열람 (운영 측 추가 답변, 판정은 `TaskScopePolicy`): 맡은 과정 안에서 내 영역 할 일은 보기·처리, 다른 영역 할 일은 내 영역의 `area.allow_cross_area_view`(CSV `can_view_other_areas`)가 Y면 **보기만**, N이면 안 보임. 다른 영역은 완료·메모 불가(API에서도 막음). 담당자의 소속 영역은 한 사람당 하나(운영 측 답변. 더미 데이터 user13의 영역 2개는 예시 오류, 시드는 그대로 넣음). 한 과정 영역에 담당자 여러 명 배정은 가능. 「내 영역 / 전체」 전환 버튼은 Y인 담당자에게만
- 서비스 토큰 원문은 발급 응답에서 한 번만. DB에는 `token_hash`, `token_prefix`만.
- API 문서(springdoc)는 **관리자만** 열람.
- 비밀값(DB 비밀번호, 웹훅 URL, API 키, 토큰)은 환경변수·`.env`에만. 저장소·로그에 남기지 않습니다.
- **물어보기 질문 원문을 애플리케이션 로그에 남기지 않습니다.**
- 업로드 파일은 확장자가 아니라 내용(PDF 매직 넘버)으로 검사. PDF 20MB, CSV 5MB.

## 환경 설정

- 설정은 프로필 분리 없이 **환경변수**로 받습니다(`application.yaml`이 `.env`, `../.env`를 optional import).
- 컨테이너 `TZ=Asia/Seoul`. `server.servlet.context-path=${BASE_PATH:/portal}`.
- 환경변수 목록·필수 여부·기본값·설명은 저장소 루트 **`docs/SPRING_BACKEND.md`** 표에 있습니다: `DB_*`, `SERVER_PORT`, `BASE_PATH`, `AUTH_MODE`, `TEST_LOGIN_PASSWORD`, `SESSION_TIMEOUT`, `SESSION_MAX_AGE`, `SESSION_COOKIE_SECURE`, `ALERT_CHANNEL`, `ALERT_WEBHOOK_URL`, `ALERT_SCHEDULER_ENABLED`, `ALERT_DUE_SOON_DAILY`, `HOLIDAY_API_KEY`, `HOLIDAY_SYNC_ENABLED`, `AI_SERVER_URL`, `NLP_SERVICE_TOKEN`, `NLP_TIMEOUT`, `SEED_PATH`, `TZ`, `JAVA_TOOL_OPTIONS`. (PDF 파일은 NLP 가 보관하므로 Spring 에 파일 저장 경로 변수는 없음)
- 새 환경변수를 추가하면 `application.yaml`, 루트 `.env.example`, `docs/SPRING_BACKEND.md` 환경변수 표(이름·필수 여부·기본값·설명)를 함께 고칩니다. `backend/README.md`는 FastAPI 포털 문서라 Spring 내용을 넣지 않습니다.
- 메모리: 운영 Mac 8GB 기준 Spring 컨테이너 상한 `1g` + `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError` + `restart: unless-stopped` 권장(`docs/SPRING_BACKEND.md` 「메모리」). compose 반영됨(#101). 측정 결과(11/18, 개발 PC): 과정 300개·할 일 2만 건에 k6 동시 사용자 100명까지 최대 545MiB(상한의 53%)라 `1g`로 충분, 병목은 DB CPU(`backend/perf/RESULT.md`). 운영 Mac에서 다시 잼.
- 저장소에는 `.env.example`만 커밋하고 `.env`는 커밋하지 않습니다.

## 테스트

- 한 명령(`./gradlew test`)으로 전체 테스트가 돌아야 하고, **공통 테스트 세트 자동 테스트가 포함**되어야 합니다.
- **순수 로직**(`schedule/` 계산기, 상태 계산, 권한 판정): Spring 없이 JUnit 5 `@ParameterizedTest`. 업무 규칙 모듈(마감, 월 주기, 재계산, 권한) **커버리지 90% 이상** 목표.
- **DB가 필요한 테스트**(리포지토리, 동시 완료, 가져오기, 로그인): 실제 PostgreSQL + pgvector로. H2로 대체하지 않습니다.
  - `@Import(TestcontainersConfiguration.class)`로 테스트용 DB를 띄웁니다. **개발 DB(`portal`)에 연결하는 테스트를 만들지 않습니다.**
- **컨트롤러 테스트**: `@WebMvcTest` + `@MockitoBean`(Spring Boot 3.4+/4.x 스타일, `@MockBean` 아님).
- 날짜가 걸린 테스트는 고정 `Clock`을 주입합니다.
- 동시 완료는 여러 스레드로 같은 할 일을 완료시켜 1건만 성공하는 것을 증명하는 테스트를 둡니다.

## 빌드/실행

```bash
# backend 폴더에서
./gradlew build          # 빌드
./gradlew test           # 전체 테스트
./gradlew bootRun        # 로컬 실행 (호스트 연결용 DB는 아래 명시 선택)

# 저장소 루트에서
docker compose --env-file .env -f compose.fastapi.yaml up -d db  # 기존 호스트 개발용 DB만

# backend 폴더에서 — 예시 데이터
./gradlew seed           # 넣기
./gradlew seedReset      # 지우기 (업무 테이블 전체)
./gradlew reseed         # 지우고 다시 넣기
./gradlew seedLarge      # 대용량(과정 300개·할 일 약 2만 건) 더하기 — 기본 예시 데이터가 먼저
./gradlew reseedLarge    # 지우고 기본 + 대용량
./gradlew perfTest       # 성능 측정 (테스트용 DB, 결과 build/reports/perf/result.md)
```

## Git / 협업 컨벤션

- **브랜치 전략**:
  - `main`: 버전 관리(릴리스) 브랜치. 직접 push 금지
  - `dev`: 통합 개발 브랜치. 작업 브랜치는 항상 최신 `dev`에서 생성
  - 작업 브랜치: `feat/기능명`, `fix/버그명`, `chore/작업명`, `docs/문서명` (예: `feat/auth-login`, `feat/business-day-calculator`)
- **PR 규칙**: 작업 브랜치 → `dev`로 PR, **팀원 리뷰 1회 이상** 후 머지(질의응답 31번, 심사 때 확인). 머지된 브랜치는 다시 쓰지 않고 새 브랜치를 만듭니다. 충돌은 작업자가 해결합니다.
- **커밋 메시지**: Conventional Commits 형식 `타입(범위): 내용`, 타입은 소문자. 범위는 선택(예: `feat(auth):`, `test(schedule):`).
  | 타입 | 의미 |
  |---|---|
  | feat | 새로운 기능 추가 |
  | fix | 버그 수정 |
  | docs | 문서 수정 |
  | style | 포맷팅 등 동작 변경 없는 수정 |
  | refactor | 리팩토링 |
  | test | 테스트 코드 작성/수정 |
  | chore | 빌드/설정 등 기타 |
  | ci | CI 설정 |
- 프로젝트 자료는 외부 공유 금지. 더미 데이터는 AI 도구에 넣어도 되지만 API 키·토큰은 금지.

## 작업 시 주의사항 (Claude 전용 가이드)

1. API를 만들기 전에 **명세서 v4의 해당 파일을 먼저 열어** 경로·필드·상태 코드·에러 코드를 그대로 따를 것. 명세서에 없는 동작은 물어보고 `명세서에 없어 정함:` 주석으로 남길 것.
2. 스키마는 **Flyway 새 버전 파일로만** 변경할 것. `V1__init_schema.sql` 등 적용된 파일은 수정하지 말 것. 엔티티는 스키마에 맞출 것(`ddl-auto: validate`).
3. 공통 테스트 세트(R/M/C/P)는 **기대값을 바꾸지 말고** 구현을 고칠 것.
4. 엔티티에 Setter를 만들지 말고 도메인 메서드·정적 팩토리로 상태 변경을 캡슐화할 것. `completion_log`, `audit_log`는 append only.
5. 권한은 **서버의 서비스 계층 공통 컴포넌트에서** 검사하고, 목록 쿼리에도 범위 조건을 넣을 것.
6. 현재 날짜는 `Clock`으로 받고, 날짜는 `LocalDate`, 시각은 `OffsetDateTime`(KST)으로 다룰 것.
7. 코드·문구·마이그레이션에 실제 업무 내용(조직·템플릿 항목명)을 넣지 말고 중립 용어만 쓸 것.
8. 비밀값과 질문 원문은 로그·저장소에 남기지 말 것. 새 설정은 환경변수 + `.env.example` + README 표로.
9. 백엔드 범위(`backend/` Spring 코드) 밖의 파일, 특히 **FastAPI 코드(`backend/portal_backend/` 등)는 요청 없이 수정·삭제하지 말 것.**
10. 비즈니스 로직에는 한글 주석으로 의도·순서·예외 상황과 근거(질의응답·테스트 번호)를 남길 것.
11. 커밋·브랜치는 위 Git 컨벤션을 따르고, `dev` 또는 `main`에 직접 커밋하지 말 것.

## 결정 사항과 미정 사항

### 결정됨
- **Spring Boot 4.1.2** 사용
- **로그인은 세션 방식** 사용: 서버가 로그인 상태(세션)를 저장하고 브라우저는 세션 ID 쿠키만 가짐. JWT·Redis는 쓰지 않음 (명세서 v4의 「세션 쿠키」와 일치, 장비 1대 운영이라 가장 단순)
  - **세션 저장소: DB** (`spring-session-jdbc`). 서버 재시작·업데이트 후에도 로그인이 유지되게 함. 세션 테이블은 **Flyway 마이그레이션(V2 이후)으로 추가**하고 자동 생성(`initialize-schema`)은 끔
  - **세션 만료 (질의응답 41번)**: 마지막 사용 뒤 **4시간**(`SESSION_TIMEOUT`), 계속 써도 로그인 후 **최대 12시간**(`SESSION_MAX_AGE`). 만료되면 `401 UNAUTHENTICATED`
  - **비활성으로 바뀌면 바로 다음 요청부터 사용 불가**(41번) → 요청마다 계정 상태를 DB에서 다시 확인(`security/AccountStatusFilter`). 로그인만 끊는 기능은 만들지 않음
  - **CSRF: Spring Security `CookieCsrfTokenRepository`**. 서버가 `XSRF-TOKEN` 쿠키를 내려주고, 프론트는 상태 변경 요청(POST/PATCH/PUT/DELETE)에 `X-XSRF-TOKEN` 헤더로 보냄 → **프론트 담당자에게 전달 필요**. 연동 API(`/api/integration/**`, Bearer 토큰)는 CSRF 검사 제외
  - 위 세 가지는 Spring Security 의존성 추가가 먼저 필요 (`feat/auth-login`에서 함께 추가)
- **가입 승인·역할 부여 범위** (질의응답 12번, 11월 5일 보완, 판정은 `security/RolePolicy`): 조직 단위 리더는 **자기 조직 단위 안에서만** 처리
  - 역할 부여: 담당자·리더까지만(관리자 불가). 리더 역할은 **자기 조직 단위 범위로만** 줄 수 있음 (조직 단위 1 리더 → 조직 단위 1 리더 O, 조직 단위 2 리더 X)
  - 가입 승인: **자기 조직 단위 소속으로만** 승인 (다른 조직 단위 소속으로 승인 X)
  - 조직 단위가 다른 경우는 **관리자만** 처리 (12번의 「상위 역할」 = 관리자. 리더 위는 관리자이고 **전체 범위 리더는 없음**). 범위 밖 요청은 `403 OUT_OF_SCOPE`
  - 리더 역할의 범위는 조직 단위(`ORG_UNIT`)·영역(`AREA`)만. `ALL` 범위는 관리자 역할에만 씀
  - API: `POST /api/admin/users/{id}/approve`(승인), `PUT /api/admin/users/{id}/roles`(역할 교체). 명세서는 역할 교체를 관리자 전용으로 적었지만 **12번이 우선**해 조직 단위 리더도 자기 조직 소속 사용자에게 사용. 리더는 관리자 역할·다른 조직 리더 역할을 주지도 빼지도 못함(`403 ROLE_NOT_ALLOWED` / `OUT_OF_SCOPE`). 승인·역할 변경은 `audit_log`(`USER_APPROVE`, `USER_ROLES_CHANGE`)에 남김
- **포털 백엔드는 Spring**: 로그인·세션·사용자 승인과 업무 API를 모두 Spring이 맡는다. 루트 `compose.yaml`이 운영 진입점 `infra/compose.production.yaml`을 include한다(db·spring·nlp·frontend Nginx, `infra/PRODUCTION_GUIDE.md`, 루트 `README.md`). 기존 FastAPI BFF(#25, `backend/portal_backend/`, `compose.fastapi.yaml`의 `portal`)는 남아 있지만 요청 없이 수정·삭제하지 않는다(주의사항 9번)
- **물어보기·문서 (11/12 결정, 명세서 v4, 아래 임시안 표 「NLP 프록시」로 구현)**: 지식(분류·예시·Q&A·PDF)과 질문 기록의 원본은 NLP 서비스. Spring은 로그인·권한 확인 뒤 같은 경로로 NLP에 넘기는 프록시만 맡는다(`Authorization: Bearer` 서비스 토큰 + `X-Portal-Context`, `ask/`). PostgreSQL의 `intent`·`qa`·`question_log` 등은 쓰지 않고, `document` 표는 템플릿 「연결 문서」(`document_id`)를 보여 주는 데만 읽는다(파일 저장·추출은 NLP). 응답은 NLP 그대로(snake_case). 연결 값은 환경변수 `AI_SERVER_URL`·`NLP_SERVICE_TOKEN`·`NLP_TIMEOUT`
- **API 명세서 v4 기준으로 진행.** (v3에서 v4로 바뀌며 물어보기·문서는 NLP 원본 + Spring 프록시로 정리됨) 아래 미정 사항은 **지금 임시안대로 구현하고 추후 다시 논의**합니다.

### 운영 측 추가 답변 (11/5 정리본 이후, 11/10~11/16)
정리본에 없는 답이라 여기에 모은다. 명세서와 다르면 이 답이 이긴다 (기준 문서 1번).

**Spring 백엔드에 해당**
- **배포 값은 환경변수로**: 주소·허용 도메인·터널 토큰처럼 환경마다 다른 값은 환경변수로 받고 `docs/SPRING_BACKEND.md` 환경변수 표에 적는다(반영됨). 실제 값과 도메인·경로는 운영 측이 운영 Mac에서 직접 넣는다
- **시험용 로그인은 운영에서 끌 수 있게**: 해커톤 기간에는 `AUTH_MODE=test`만 쓰고 외부에 공개하지 않으므로 앞단 인증은 필요 없다. `AUTH_MODE`가 `test`가 아니면 시험용 로그인이 꺼진다(`TestAuthProvider`, 반영됨)
- **메모리·디스크**: 운영 Mac은 M1 iMac 메모리 8GB(CI 러너와 별도 환경). 서비스별 메모리 상한과 디스크 경고 기준값을 설정값으로 두고 권장값을 배포 가이드에 적는다 → Spring은 `docs/SPRING_BACKEND.md` 「메모리」에 컨테이너 상한·JVM 옵션 권장값(k6 측정으로 `1g` 확인, compose 반영됨(#101))
- **공휴일**: 공공데이터포털 특일정보 API를 쓴다. 운영 Mac에서 외부 인터넷 호출 가능, 서비스 키는 최종적으로 운영 측이 발급 → `HOLIDAY_API_KEY` 환경변수로 받는다(반영됨)
- **Google 로그인**(운영 측이 붙임): 사이트 접속 → 로그인 → 구글 인증 → 사이트로 복귀. 처음 온 사람·승인 전인 사람도 로그인은 되고 「승인 대기」 화면만 보인다(다른 기능 불가). 사용자 정보는 이메일만 저장(구글 계정 고유값 저장 안 함) → 지금 구조와 같음(`AuthProvider` 교체, PENDING은 `/api/me`·로그아웃만)

**11/16 답변** (임시안 표에서 빼고 여기로 옮김)
- **리더의 과정 배정 변경 범위**: 임시안 그대로. 조직 단위 리더는 자기 조직 과정 전체 영역, 영역 리더는 모든 조직 과정의 자기 영역만, 폐쇄된 조직 과정은 관리자만 (`RolePolicy.requireCanAssign`)
- **영역 리더의 가입 승인·역할 부여**: 임시안 그대로 불가 (조직 단위 리더는 위 「결정됨」대로)
- **승인할 때 이름 입력**: 가입 신청을 받아 승인하는 구조이므로 승인하면서 이름을 넣는다. `POST /api/admin/users/{id}/approve` Body에 `name` 필수(앞뒤 공백 제거, 50자 이하, 없으면 400 `VALIDATION_FAILED`), 감사 로그 `changes`에 이전·이후 이름. 로그인 때는 이메일 @ 앞부분을 임시 이름으로 둔다 (반영됨)
- **확인 필요 항목도 메신저로**: 완료 기록이 바뀐 템플릿·일정과 맞지 않는 할 일(`needsAttention`, 23·26번)을 하루 1회 알림에 「🟡 확인 필요」 단계로 넣는다. 받는 사람은 해결 표시를 할 수 있는 사람(23번 답: 16번 확인 범위) = 관리자 전체 + 리더는 확인 범위만(영역 리더가 보기만 하는 같은 조직 다른 영역은 뺌), 담당자는 안 받음. 할 일마다 한 번(마지막 완료 `task.completed_at` 뒤에 보낸 것만 침 → 완료 취소·다시 완료 뒤 또 어긋나면 한 번 더). 매일 다시 보내지 않는 이유는 해결 표시 전까지 끝없이 가기 때문(해결 표시는 아래 임시안 표 「확인 필요 해결」). `alert.stage`에 `NEEDS_ATTENTION` 추가(V4) (반영됨)
- **공통 업무 담당(R&R)**: 공통으로 두고 R&R을 고를 수 있게, 필요하면 관리자가 지정 → **할 일별로 맡기**(팀 결정). 영역 없는 할 일에 맡은 사람(`task.owner_id`, V5)을 둔다. 비어 있으면 지금처럼 과정 담당자 모두의 일, 있으면 그 사람만 담당자로서 완료·메모(다른 담당자는 보기만, 「내 할 일」·홈·알림에서도 빠짐). 담당자가 「내가 맡기」로 고르거나 확인 범위 리더·관리자가 지정. 과정 담당에서 빠지면 맡은 미완료 공통 업무는 비움. API는 아래 임시안 표 「공통 업무 맡기」 (반영됨)
- **관리자가 사용자를 미리 등록**: 관리자가 이메일·이름 등을 넣어 한 명씩 권한을 주는 구조도 가능(예: Google Sheets 연동) → 한 명씩 등록하는 API부터 (`POST /api/admin/users`, 아래 임시안 표). 등록하면 바로 활성이라 처음 로그인부터 승인 대기 없이 쓴다. 신청·승인 구조(4.1)도 그대로 둔다. CSV·Google Sheets 일괄 등록은 하지 않기로 함

**11/17 답변 (마감 알림)** — 백엔드 제안 5개를 그대로 받고 두 가지를 더함 (반영됨, 구현은 아래 임시안 표 「하루 1회 메신저 알림」)
- **담당자**: 본인의 기한 지남·임박·**7일 안 마감**을 하루 1통으로. 7일 안은 따로 알리지 않고 이 목록에만(`alert.stage` `DUE_WEEK`, V6)
- **리더**: 범위 안 기한 지남·임박을 **과정별 건수 + 마감 가까운 순 10건**. 영역 리더는 **지정 영역만** → 알림은 확인할 수 있는 할 일만(`TaskScopePolicy` 확인 권한). 화면·API의 「보기만」(`canConfirm`)은 그대로. 폐쇄된 조직 과정은 화면처럼 모든 리더가 받음(팀 결정, 아래 임시안 표)
- **관리자**: 항목 없이 **담당자별 건수만**(운영 측 코멘트). 공동 담당은 사람마다, 맡은 사람이 있으면 그 사람만, 비활성·승인 대기는 빼고, 남는 사람이 없으면 「담당자 없음」. 확인 필요도 건수만
- **임박**: **매 영업일 계속**(운영 측 코멘트: 첫날 한 번이면 시급성을 놓칠 수 있음, 「고려 중」이라 `ALERT_DUE_SOON_DAILY=false`로 할 일마다 한 번으로 되돌릴 수 있게 둠)
- **장비가 꺼져 있던 날**: 몰아 보내지 않고 켜진 날 한 번(그날 아직 안 보냈을 때) — 이미 그렇게 동작
- **슬랙**: 채널 웹훅 하나에 사람별 메시지(이름 적음). DM은 슬랙 앱·계정 연결이 필요해 범위 밖 — 이미 그렇게 동작
- 발송 시각 기본 09:00, 임박 기준 기본 3영업일(설정값) — 이미 그렇게 동작

**부재 대리** (명세서 v4에는 영역의 `delegationEnabled` 값만 있고 API는 없음. Spring·FastAPI 중 어디서 만들지는 팀에서 정한다)
- 대리 중 **원래 담당자가 퇴사(비활성)**: 대리는 정한 종료일까지 두고, 리더에게 「퇴사한 담당자의 대리가 진행 중이니 담당자 변경이 필요」하다고 알린다. 새 담당자는 관리자가 담당자 변경으로 정한다
- 대리 중 **대리인이 퇴사(비활성)**: 그 대리는 바로 효력이 없어지고, 리더에게 「대리인을 다시 지정해야 한다」고 알린다
- 대리가 진행 중인 영역의 **`delegationEnabled`를 끄면**: 진행 중인 대리는 종료일까지 두고 새 대리 지정만 막는다(끝내려면 관리자가 직접 해제)
- 대리 중 관리자가 **담당자 변경으로 원래 담당자를 그 과정에서 빼면**: 그 과정의 대리도 함께 끝난다
- **「전체 과정」으로 지정한 대리** 기간에 원래 담당자가 새 과정을 맡으면 그 과정도 자동으로 대리에 포함한다. 과정을 골라서 맡긴 대리는 고른 과정만

**다른 담당 영역 (참고)**
- 접속 프록시: 운영 Mac에는 cloudflared가 없다. Compose에 터널 서비스를 넣으면 토큰을 환경변수로 받는다. 「프록시 뒤 동작」은 Cloudflare 임시 주소로 확인하면 충분하다
- 백업: 운영 Mac에 동기화된 구글 드라이브(운영 때는 공유 드라이브, 운영 관리자만 접근) 폴더로 복사. 경로는 설정값, 시험은 로컬 폴더. 사용자 정보가 있으므로 공개키 방식(age 또는 gpg)으로 암호화하고 복호화 키는 운영 측이 Mac 밖에 보관, 복원 절차를 README에. 보관 기간 기본 14일(설정값), 여유가 되면 월 1개씩 더 길게 보관하는 옵션
- CI: 운영 Mac은 아직 구성 전(로켓단 종료 후 새로 설치), CI 잡은 운영 포털과 분리된 환경에서 돈다. 러너는 `runs-on: [self-hosted, linux, itlab]`(7개 팀 공용 CI 전용 Ubuntu VM, 운영 데이터·비밀값 없음, 팀 간 완전 격리는 아님). 키는 GitHub Secrets로만 넘기고 러너에 파일로 남기지 않는다. 테스트 DB·컨테이너는 잡 안에서 띄우고 외부 포트를 열지 않는다. 조직이 무료 플랜이라 main 보호 규칙·Code Owner 강제는 어렵다(리뷰 요청 알림 정도)
- 포트폴리오용 시연 환경은 자유롭게 구성해도 된다

### 임시안으로 진행 (추후 논의)
- 임시안으로 구현한 곳에는 `// 임시안: <항목>` 주석을 남겨 결정이 바뀌면 바로 찾을 수 있게 합니다.
- 임시안 판단은 설정값이나 한 곳의 판정 로직에 모아서 바꾸기 쉽게 만듭니다.

| 항목 | 임시안 |
|---|---|
| `GET /api/tasks/my`의 `date`·`scope` 의미 | `date`는 상태(OVERDUE 등) 계산 기준일(없으면 오늘). `scope=area`(기본)는 내가 담당인 할 일, `scope=all`은 맡은 과정의 모든 영역이며 내 영역이 다른 영역 열람 허용(Y)일 때만 넓어짐(N이면 area와 같음, 400 아님). 폐쇄된 조직 과정은 리더·관리자 역할이 없으면 빠짐 |
| 가져오기 `dryRun=false` 동작 | 명세서에서 「확인 필요」라 미리보기(`dryRun=true`)만 받고 `false`·없음은 400. 적용은 `POST /api/admin/imports/{jobId}/apply`로만 (오류 줄이 있으면 적용 불가라 미리보기를 거치게 함, 27번) |
| P01~P03·P05 「거부」 HTTP 코드 | 403 (`FORBIDDEN` / `OUT_OF_SCOPE`). P03은 해당 없음 |
| 승인 대기 계정의 `/api/me` 호출 | 가능 |
| 서버가 받는 날짜 범위 (명세서에 없음, PR #117 리뷰) | 2000-01-01 ~ 2100-12-31(`common/time/AllowedDates`, 공휴일 조회 year 범위와 같음). 과정 등록·일정 변경·미리보기, 회사 휴무일 추가·영향 미리보기는 밖이면 400 `VALIDATION_FAILED`, CSV 가져오기는 그 줄 `DATE_OUT_OF_RANGE`. 조회 필터(from·to)는 막지 않음. 프론트 날짜 칸 min·max 도 이 값에 맞춤 |
| 상시 업무를 하루 1회 메신저 목록에 포함 | 포함 안 함 |
| 새 템플릿 항목을 진행 중인 과정에 적용 | 종료되지 않은 과정에 생성 |
| 잘못 만든 템플릿 항목 처리 (명세서에 없음) | 지우지 않고 「사용 안 함」(`PATCH ... {"active": false}`). 미완료 할 일 OBSOLETE, 완료 할 일은 기록 유지 + needsAttention(23번). 다시 켜면 종료되지 않은 과정에만 생성. 사업 변경은 불가(끄고 맞는 사업에 새로 등록) |
| 과정 경고 | `UNASSIGNED_AREA`는 그 영역 할 일이 있는데 담당자가 없을 때, `INACTIVE_USER`(비활성 담당자) 추가 |
| 일정 변경 때 완료 할 일의 확인 필요 | 월 주기 기간이 달라지거나 없어진 경우만 (C01: 시작일·종료일 기준 완료 건은 표시 안 함) |
| 리더 확인 대기 표현 (명세서 확인 목록 4번) | `status: AWAITING_REVIEW` (완료 + 확인 필요 + 확인 전). `isDone`은 true (21번) |
| 영역 없는 할 일의 담당자 | 그 과정 담당자 모두 (`TaskAssignment`). 맡은 사람(`owner_id`)이 있으면 그 사람만 (11/16 답변) |
| 확인 필요 해결 `POST /api/tasks/{id}/attention/resolve` (명세서에 없음, 운영 측 요청 「해결했다」 버튼, 23·26번) | 확인 범위의 리더·관리자(23번 → 16번 표, `TaskActionPolicy.canResolveAttention`). 본문 `{memo}` 선택. 완료 기록·리더 확인·마감은 그대로 두고 `needs_attention`만 끔 → 알림 확인 필요 단계에서도 빠짐. 처리 기록 `ATTENTION_RESOLVE`(V7, 메모 포함), 감사 로그 `TASK_ATTENTION_RESOLVE`. 응답은 할 일 상세, 상세 `permissions`·목록 줄에 `canResolveAttention`. 판정 순서: 404·403 → 상시 409 `TASK_ALWAYS_OPEN` → 확인 필요 아님 409 `TASK_NOT_NEEDS_ATTENTION`(명세서에 없는 코드) → 담당자 403 `FORBIDDEN`, 범위 밖(보기만 포함) 403 `OUT_OF_SCOPE`. 임시안(`Task.resolveAttention` 주석): 완료 할 일은 계산값을 바꾸지 않아, 해결 뒤 같은 템플릿을 다시 고치거나 일정을 다시 바꾸면 이미 해결한 어긋남으로 다시 확인 필요가 됨(`Task.resolveAttention`) |
| 공통 업무 맡기 API (명세서에 없음, 11/16 답변) | `POST /api/tasks/{id}/claim`(내가 맡기: 그 과정 담당자, 비어 있을 때만, 이미 내가 맡았으면 200, 다른 사람이 맡았으면 409 `TASK_ALREADY_CLAIMED`) · `POST /api/tasks/{id}/claim/cancel`(맡은 본인 또는 확인 범위 리더·관리자, 비었으면 200) · `PUT /api/tasks/{id}/owner` `{"email": "…" \| null}`(확인 범위 리더·관리자, 그 과정 담당자인 활성 사용자만, 아니면 422 `OWNER_NOT_ASSIGNEE`, null이면 비움). 응답은 할 일 상세, 상세·목록에 `owner`(`{email, name}` 또는 null), 상세 `permissions`에 `canClaim`·`canReleaseClaim`·`canAssignOwner`. 영역 있는 할 일은 409 `TASK_NOT_COMMON`, 완료된 할 일은 409 `TASK_ALREADY_DONE`(완료 취소해도 맡은 사람은 그대로). 감사 로그 `TASK_OWNER_CHANGE`(이전·이후 ID, `via` CLAIM·RELEASE·ASSIGN) |
| 대신 완료의 `onBehalfOf` (명세서 제안) | 그 영역의 첫 담당자(배정 순서), 영역 없는 할 일은 맡은 사람, 없으면 과정의 첫 담당자. 없으면 null |
| 완료 취소 뒤 할 일 (C02) | 미완료로, 리더 확인 해제, 마감은 지금 일정으로 재계산, needsAttention 해제. 지금 계산에 없으면(템플릿 사용 안 함·주기 사라짐) OBSOLETE |
| 처리 API 판정 순서 | 404·403(볼 수 없음) → 409 상시 업무 → 409 상태 → 403 권한 |
| 리더 확인 일괄 (명세서 제안) | 리더·관리자만(아니면 403). 할 일마다 따로 처리해 성공 건은 반영, 실패 코드는 단건과 같음. 같은 ID는 한 번만 |
| 목록 상태 필터·정렬 | 상태는 SQL에서 계산해 필터·페이지가 맞게 함. 이름 정렬은 ICU 정렬(`und-x-icu`, 가나다순). 상시 업무는 어떤 정렬이든 맨 뒤 |
| `GET /api/tasks` 리더 범위 (`scope=leader`) | 리더로서 볼 수 있는 할 일 전체(`TaskScopePolicy`와 같음, 16번): 자기 조직 과정 + 모든 조직의 자기 영역 + 영역 리더 소속 조직의 다른 영역(보기만) + 폐쇄된 조직 과정. 「보기만」 건은 확인 대기 목록에도 나오지만 확인하면 403이라, 목록 각 줄에 `canConfirm`(명세서에 없는 추가 필드, 상세 `permissions.canConfirm`과 같은 이름·판정, 내 할 일·과정별 할 일 목록에도 옴)를 넣어 화면이 확인 버튼을 끌 수 있게 함. 관리자는 scope와 상관없이 전체, 리더의 `scope=all`은 403 `FORBIDDEN`, scope 없으면 400 |
| 담당자 홈 `GET /api/home/assignee` (명세서 제안) | 대상은 `/my` 기본 범위(내가 담당인 할 일, 폐쇄된 조직 제외). `counts.courses`는 담당 과정 중 끝나지 않은 과정(종료일 ≥ 오늘). `nextTask`는 오늘 이후 마감인 미완료 중 가장 빠른 것(기한 지남은 `counts.overdue`로 따로). `week.count`는 그날 마감 전체(완료 포함), `hasOverdue`는 그날 마감 중 기한 지난 미완료가 있는지 |
| 리더 홈 `GET /api/home/leader`, `/feed` (명세서 제안) | 대상은 `GET /api/tasks?scope=leader`와 같은 범위(관리자는 전체). `awaitingReview`는 그 목록의 확인 대기 total(보기만 하는 건 포함). `overdueTrend`는 이번 주 포함 6주(월~일), 그 주 마감인데 마감일까지 완료 안 된 할 일(지금 미완료 + 늦게 완료), 오늘 이후 마감은 안 셈. `courseProgress`는 끝나지 않은 과정의 진행률로 과정 목록·상세 `progress`와 같은 값(마감 지난 할 일 중 완료 비율, 내림, 상시 제외). `feed`는 범위 안 처리 기록 최신순, 메모 없으면 `""`. `/feed`에도 `business` 선택 파라미터를 더함. 리더·관리자 아니면 403 |
| 과정 조회 `GET /api/courses`, `/{id}`, `/tasks`, `/changes` (명세서 제안) | 볼 수 있는 과정은 `security/ScopeSql.COURSE_SQL`: 관리자 전체, 리더는 폐쇄된 조직 + 자기 조직 + 자기 영역 할 일이 있는 과정 + 영역 리더 소속 조직(보기만), 담당자는 배정 과정(폐쇄된 조직 제외). 못 보면 403 `OUT_OF_SCOPE`(P01 「요약」), 보관·없음 404. 과정별 할 일은 `TaskScopePolicy`와 같은 기준(`COURSE_TASK_SQL`). 응답 모양은 관리용 과정과 같음(진행률·경고 포함). 변경 이력의 `changes`는 달라진 시작일·종료일만, `actor`는 바꾼 사람(CSV 가져오기는 적용한 관리자), 기록에 사람이 없으면 null |
| 과정 CSV 가져오기 (명세서 제안 구조) | 열은 이름으로 읽고 7개 필수(`external_key` `business` `name` `start_date` `end_date` `capacity` `org_unit`), `assignee_<영역 code>`는 있는 영역만 그 목록으로 바꿈(빈 칸 = 담당자 없음, 열 없는 영역은 그대로). 필수 열 없음·모르는 `assignee_` 열은 파일 전체 400. 줄 `line`은 머리글 다음 줄이 1(명세서 예시), 「이번 파일에 없음」은 `line: null`. 명세서 줄 오류 코드 외에 `VALUE_REQUIRED`(과정명·날짜 빈 칸) `VALUE_TOO_LONG` `EXTERNAL_KEY_DUPLICATED`(파일 안 중복) `UNKNOWN_ORG_UNIT` `INVALID_EMAIL` `BUSINESS_CHANGED`(등록된 과정의 사업 변경 불가) 추가. `changes`는 `{field, before, after}`, field는 `name` `startDate` `endDate` `capacity` `orgUnit` `assignee_<code>`(담당자는 `;`로 이은 값). 파일 형식은 내용으로 확인(UTF-8 글자 파일만, 엑셀·EUC-KR 등은 `UNSUPPORTED_FILE_TYPE`). 적용은 저장한 원래 값으로 다시 판정해 오류가 생기면 422, 작업 건수도 다시 판정한 값으로 바꿈. 감사 로그는 `COURSE_IMPORT`(작업) + 추가 과정 `COURSE_CREATE` + 바뀐 과정 `COURSE_IMPORT_UPDATE`. `last_imported_at`은 파일에 있던 과정(추가·변경·그대로) |
| 관리자 설정 `GET`·`PATCH /api/admin/settings`, `POST .../alert-test` (명세서 제안, 30번) | 관리자 전용. 값은 `setting` 단일 행(`master/entity/Setting`), `authMode`·`alertChannel`(`ALERT_CHANNEL`)·`webhookConfigured`(`ALERT_WEBHOOK_URL` 있는지)·`timezone`은 읽기 전용(보내면 400). PATCH는 보낸 항목만, 모르는 필드는 무시, 바꿀 항목이 없으면 400, 하나라도 틀리면 아무것도 안 바꿈. `allowedDomains`는 소문자·앞 「@」 제거·중복 제거(빈 배열 = 제한 없음, 20개까지), `alertSendTime`은 `HH:mm`(엄격, 24:00 거부), `dueSoonBusinessDays` 0~30, `questionLogRetentionDays`는 null(삭제 안 함) 또는 1~3650(질문 기록은 v4에서 NLP 원본이라 Spring은 저장만). 같은 값이면 기록 안 남김, 바뀌면 `updated_by`·감사 로그 `SETTING_UPDATE`(바뀐 항목 이전·이후). 알림 테스트는 `alert/sender/AlertSender`로 한 번 보내고 웹훅 없음·메신저 거부·연결 실패는 502 `ALERT_SEND_FAILED`(이유를 메시지에, 웹훅 주소는 로그·응답에 안 남김). 채널별 본문은 `AlertChannel`(디스코드 `content` 2000자, 슬랙 `text`), 길면 줄 단위로 나눠 보냄 |
| 서비스 토큰·연동 API `/api/admin/api-clients`, `/api/integration/courses/...` (명세서 제안, F25, P04·P05) | 토큰 관리는 관리자 전용. 원문은 `axk_` + 무작위 32바이트(base64url), **발급 응답에서 한 번만** 보여 주고 DB에는 SHA-256 해시·앞 12자만. 이름 앞뒤 공백 제거·100자 이하(같은 이름 허용), `scope`는 `READ`·`WRITE`(지금 연동 API는 조회만이라 둘 다 조회), `businesses`는 사업 이름(없는 이름 400, 빈 배열 = 모든 사업). 목록은 발급 최신순·원문 없음, 폐기는 `REVOKED`로 남고 다시 폐기해도 204, 없는 ID 404. 호출 기록은 최신순, `from`·`to`는 KST 날짜 양 끝 포함, 토큰 없음·틀림 호출도 남음(`clientId`·`clientName` null, `clientId`는 명세서에 없는 추가 필드). 감사 로그 `API_CLIENT_ISSUE`(원문 없이 앞자리만)·`API_CLIENT_REVOKE`. 연동 API는 **별도 보안 체인**(`security/IntegrationSecurityConfig`)에서 `Authorization: Bearer`만 받고 세션·CSRF를 쓰지 않음: 토큰 없음·틀림·폐기 401 `INVALID_TOKEN`(사람 세션만 있어도 401), 토큰으로 일반 API는 사람 체인에서 401(P05). 모든 호출을 `api_call_log`에 남기고 `last_used_at` 갱신. 요약 건수는 화면 목록과 같은 상태 SQL(`task/service/CourseSummaryReader`), 상시 업무 제외, `done`은 확인 대기 포함, `nextDue`는 오늘 이후(오늘 포함) 마감 미완료 중 가장 빠른 것(기한 지남은 `overdue`), `lastActivityAt`은 마지막 처리 기록 시각. 허용 밖 사업·보관 과정은 404(단건)·빠짐(목록). 목록은 시작일·외부 키 순, `business`가 허용 밖이면 빈 목록, `from`은 종료일이 그날 이후인 과정 |
| 감사 로그 조회 `GET /api/admin/audit` (명세서 제안, F19) | 관리자 전용. 최신순(시각, 같으면 ID 내림차순). `from`·`to`는 KST 날짜 양 끝 포함(from > to 400), `user`는 처리한 사람 이메일(대소문자 무시, 없는 이메일은 빈 목록), `action`은 `AuditAction` 이름(대소문자 무시, 모르면 400), size 1~100. `detail`은 대상 표의 지금 이름(과정 「외부 키 과정명」, 할 일 「과정명 · 할 일명」, 사용자 「이름 (이메일)」, 템플릿·기준 정보는 이름, 가져오기는 「파일 · 추가 n · 변경 n」), 대상이 지워졌으면 기록의 값. 명세서에 없는 `changes`(저장한 JSON 그대로) 추가. `actor`는 기록에 사람이 없으면 null. **할 일 처리(완료·취소·확인·확인 취소·메모)도 같은 트랜잭션에서 감사 로그를 남김**(`TASK_COMPLETE` 등, 대상 `TASK`, changes는 처리 기록 ID·역할·대신 처리 대상 ID·메모 있었는지, 메모 내용은 처리 기록에만). 시드로 넣은 처리 기록은 감사 로그에 없음 |
| 과정 삭제·복원 `DELETE /api/admin/courses/{id}`, `POST .../restore` (명세서 제안, 22·28번) | 관리자 전용. 그 과정 할 일에 처리 기록(`completion_log`, 메모 포함 어떤 동작이든)이 하나라도 있으면 보관(`deleted_at`·`deleted_by`, 할 일·처리 기록 그대로) → `ARCHIVED`, 없으면 실제 삭제(할 일·배정·일정 이력·알림은 DB CASCADE) → `DELETED`. 보관된 과정은 모든 목록·상세·할 일 처리·재계산에서 빠지고(404) 보관 목록(`archived=true`)에만 나옴. 보관된 과정 다시 삭제·변경은 404. 복원은 할 일을 다시 계산하지 않음(보관 동안 지난 마감은 기한 지남으로 보임), 응답은 과정 관리 목록 항목, 보관 안 된 과정은 409 `COURSE_NOT_ARCHIVED`. 외부 키는 보관 중에도 유지(가져오기·등록은 `EXTERNAL_KEY_ARCHIVED`). 감사 로그 `COURSE_DELETE`(`result` 포함)·`COURSE_RESTORE` |
| 하루 1회 메신저 알림 (`alert/`, 4.10·24·30번) | `AlertScheduler`가 1분마다 `AlertJobRunner`를 불러, 영업일이고 설정 `alert_send_time`(KST)이 지났고 오늘 안 돌았으면 보냄(서버가 늦게 켜져도 그날 안이면 바로 = 놓친 실행 재실행). `scheduled_job`(`ALERT_DIGEST`)을 RUNNING으로 바꾸는 UPDATE 하나로 한 번만 돌게 하고, RUNNING이 1시간 넘으면 다시 잡음, FAIL이면 10분 뒤 다시 시도. 받는 사람은 활성 사용자 중 역할 있는 사람. 대상은 화면 목록과 같은 SQL로 역할마다 칸을 나눠 읽음(`task/service/AlertTaskReader` `Digest`, 위 「11/17 답변」): 담당자 「내 할 일」(`/my` 기본 범위, 기한 지남·임박·7일 안) · 리더 「리더 요약」(`scope=leader` 범위 중 확인할 수 있는 할 일만, 기한 지남·임박. 폐쇄된 조직 과정은 화면과 같게 모든 리더(팀 결정: 10번 「다른 조직 리더가 관리」, 담당자는 못 봄. 운영해 보고 많으면 그 조직 단위·그 영역 리더만으로 되돌림 — `canReviewForAlert` 임시안 주석)) · 관리자 「전체 요약」(전체, 기한 지남·임박, 할 일마다 활성 담당자). 기한 지남·임박·7일 안은 매 영업일(같은 날 보낸 줄은 다시 안 보냄). `ALERT_DUE_SOON_DAILY=false`면 **임박은 할 일마다 그 사람에게 한 번**(성공한 적 있으면 안 보냄. 단 마감일이 바뀌거나(밀림·당겨짐) 완료되면 `task.alert_reset_at`을 지금으로 바꿔 그 전 알림은 안 침 → 다시 임박이 되면 한 번 더, `Task` 엔티티에서 처리). 상시·완료는 안 보냄. 확인 필요(needsAttention)는 관리자·확인 범위 리더에게 할 일마다 한 번(위 「11/16 답변」). 한 사람에게 하루 한 통(`AlertMessageFormatter`): 내 할 일은 단계마다 20건까지 + 「외 N건」, 리더는 과정별 건수 + 마감 가까운 순 10건, 관리자는 담당자별 건수(확인 필요도 건수), 역할이 여러 개면 칸을 이어 붙임, 보낼 것이 없으면 안 보냄. `alert` 줄은 할 일 × 단계 × 받는 사람(칸이 달라도 한 줄). `alert` 표에 PENDING으로 넣고 보낸 뒤 SUCCESS·FAIL(`error_message`). 웹훅이 없으면 아무것도 안 넣고 작업만 FAIL. 같은 웹훅을 쓰는 서버가 여럿이면 중복 발송되므로 `ALERT_SCHEDULER_ENABLED=false`로 하나만 켬(테스트는 끔) |
| 공휴일 조회 `GET /api/holidays` (명세서 제안) | 로그인한 사람 모두. `holiday` 표 그대로(마감 계산과 같은 쉬는 날), 그해 1/1~12/31 날짜순, `year` 없으면 올해(KST), 2000~2100 밖이면 400. `source`는 `API`·`MANUAL` |
| 물어보기·문서 NLP 프록시 (04·07, 명세서 v4 README 「물어보기 연결」) | `ask/`: `AskProxyController`가 04(로그인 사용자) 7개·07(관리자, 아니면 403) 9개 경로만 받아 `NlpProxyService`가 같은 경로·쿼리·본문으로 NLP(`AI_SERVER_URL`)에 넘김. 예외 `PATCH /api/admin/ask-settings` → NLP `/api/admin/settings`. 헤더는 새로 만듦: `Authorization: Bearer ${NLP_SERVICE_TOKEN}` + `X-Portal-Context`(`PortalContextFactory`: base64url JSON `{id, name, role(admin·leader·member, 가장 높은 역할), businesses}`, 사업은 **`[{id(숫자), name}]`**(NLP 담당과 합의: NLP 는 ID 로 구분, 이름은 표시용 → 사업 이름을 바꿔도 지식이 어긋나지 않음), 관리자는 끈 사업 포함 전체·그 밖은 사용 중 전체, `;`·100자 초과 이름은 뺌) + 본문 있으면 Content-Type, 파일이면 Range. 쿠키·CSRF 헤더는 안 넘김. 본문은 Content-Length 로(NLP가 chunked 거부), 21MB 넘으면 413. 응답은 상태·본문 그대로 흘려보냄(Content-Type·Content-Range·Accept-Ranges·Content-Disposition·Cache-Control, NLP 오류 형식 그대로 — NLP 담당 확인). **NLP 401(토큰·문맥 문제)만 503 `NLP_UNAVAILABLE`로 바꿈**(브라우저가 로그인 만료로 오해하지 않게). 연결 실패·주소/토큰 없음 503 `NLP_UNAVAILABLE`, `NLP_TIMEOUT`(기본 30s) 넘으면 504 `NLP_TIMEOUT`. 문서 업로드는 multipart 원본을 그대로 넘기려고 그 경로만 Spring이 파싱하지 않음(`NlpMultipartConfig`). PDF 원본 경로만 `X-Frame-Options: SAMEORIGIN`(사이트 안 뷰어), 나머지 DENY(`SecurityConfig`). 질문 원문은 로그에 안 남김. 미정: 타임아웃·업로드 처리 방식(NLP 담당 확인 중) |
| 기준 정보 등록·수정 `POST`·`PATCH /api/admin/businesses` · `areas` · `org-units` (명세서 제안) | 관리자 전용(리더 403). 삭제 없이 `active=false`, 끈 항목도 목록에 나오고 이미 연결된 과정·사용자·역할은 그대로. 순서 없으면 맨 뒤(최댓값+1), 이름 앞뒤 공백 제거·100자 이하, 이름 겹치면 409 `NAME_DUPLICATE`. 영역 code는 `[a-z][a-z0-9_]{0,29}`(가져오기 열 `assignee_<code>`), 겹치면 409 `CODE_DUPLICATE`(명세서에 없는 코드), PATCH에서 다른 code면 400. 과정·템플릿은 사업을 ID로 이어서 이름을 바꿔도 그대로. 감사 로그 `MASTER_CREATE`·`MASTER_UPDATE`(대상 `BUSINESS`·`AREA`·`ORG_UNIT`, 바뀐 항목만) |
| 휴무일 관리 `/api/admin/holidays` (명세서 제안, 25번) | 관리자 전용. 회사 휴무일(`MANUAL`) 추가·삭제 시 같은 트랜잭션에서 `TaskGenerationService.syncHolidays()`로 마감 재계산: 보관 안 된 과정의 **미완료이면서 마감이 오늘 이후(오늘 포함)** 인 할 일만, 완료·마감 지난 할 일·새 계산에 없는 할 일은 그대로, 새 할 일도 안 만듦. 응답 `recalculatedTasks`. 같은 날짜 409 `HOLIDAY_DUPLICATE`, 공휴일(`API`) 삭제 403 `HOLIDAY_READONLY`. `impact?date=`는 그날을 켜거나(쉬는 날이면 풀어) 같은 기준으로 바뀔 건수만 셈(`holiday` 필드 추가). 공휴일 갱신 `sync`는 공공데이터포털 특일 정보 API(`master/service/SpecialDayClient`, 키 `HOLIDAY_API_KEY`, 인코딩·디코딩 키 모두)로 **올해·내년(KST)** 쉬는 날을 받아 `HolidaySyncService`가 그해 `API` 행만 맞춤(없어진 날 삭제·이름 변경·새 날 추가, `MANUAL`은 그대로, 같은 날에 회사 휴무일이 있으면 공휴일은 안 넣음). 바뀐 것이 있으면 휴무일 추가·삭제와 같은 기준으로 마감 재계산 + 감사 로그 `HOLIDAY_SYNC`(대상 `HOLIDAY`, 자동 갱신은 사람 없음). 응답 200 `{result, added, removed, ranAt, recalculatedTasks}`(명세서 그대로). **올해가 빈 목록이면 실패**(키·API 문제로 공휴일이 지워지지 않게), 내년이 비어 있으면 발표 전으로 보고 그해는 그대로. 키 없음·연결 실패·오류 응답·읽을 수 없는 응답(틀린 키는 XML)은 아무것도 안 바꾸고 `scheduled_job`(HOLIDAY_SYNC)에 FAIL 기록 후 502 `HOLIDAY_SYNC_FAILED`(이유를 메시지에, 키는 로그·응답에 안 남김). 자동 갱신은 `HolidaySyncScheduler`가 1시간마다 확인해 마지막 성공 뒤 하루(`holiday.sync.interval`), 실패 뒤 1시간(`holiday.sync.retry-after`)이 지났으면 실행, 키가 없으면 안 돎, `HOLIDAY_SYNC_ENABLED=false`로 끔(테스트는 끔). `sync-status`는 그 기록(FAIL → `FAILED`, 시각 KST)과 키 설정 여부. 감사 로그 `HOLIDAY_CREATE`·`HOLIDAY_DELETE`·`HOLIDAY_SYNC` |
| 사용자 미리 등록 `POST /api/admin/users` (명세서에 없음, 11/16 답변) | 관리자 전용(리더 403). Body는 승인과 같고 `email`만 더함: `{email, name, orgUnit, areas, roles}`(같은 검증, 이메일은 앞뒤 공백 제거·소문자). 201 `{user, linkedCourseCount}`(승인 응답과 같은 모양), 바로 `ACTIVE`. 같은 이메일의 빈 과정 담당 자리는 연결(29번). 허용 도메인 밖이면 403 `DOMAIN_NOT_ALLOWED`(로그인과 같은 기준), 있는 이메일은 409 `EMAIL_DUPLICATE`, 승인 대기 이메일이면 409 `USER_PENDING`(승인·거절로). 감사 로그 `USER_CREATE` |
| 가입 거절 사유 `POST /api/admin/users/{id}/reject` (명세서는 선택, 11/20 필수로 바꿈) | `reason` 필수·500자 이하(`@NotBlank`). 없거나 빈칸이면 400 `VALIDATION_FAILED`(`fields`), 본문이 없으면 400 「요청 본문을 읽을 수 없습니다.」. 리더 승인 화면이 필수로 받고 있어 맞춤(관리자 팝업은 프론트 수정 필요). 사유는 감사 로그 `USER_REJECT`의 `reason` |
| 사용자 수정 `PATCH /api/admin/users/{id}` (명세서 제안) | 관리자 전용. 이름·`orgUnit`(이름)·`areas`(이름, 0~1개, `[]`면 없음)·`status`(`ACTIVE`/`INACTIVE`). 승인 대기 사용자는 409 `USER_PENDING`(명세서에 없는 코드, 승인·거절로 처리). 마지막 활성 관리자 비활성은 422 `LAST_ADMIN`. 활성이 되는데 소속 조직 단위가 없으면 400(거절된 사람 다시 켤 때). 비활성은 다음 요청부터 세션 종료(41번). 응답 `{ user }`, 감사 로그 `USER_UPDATE`(바뀐 항목만) |
| 설정 내보내기·가져오기 `GET /api/admin/export`, `POST /api/admin/import` (명세서 제안, F26) | 관리자 전용. `kind`는 `templates`·`lists`(사업·조직 단위·영역)·`settings`(v4: intents·qa 는 NLP 원본이라 없음). 파일은 JSON `{format: "portal-config", version: 1, kind, exportedAt, ...}`, 서버마다 다른 ID 없이 템플릿 = 사업 이름 + 템플릿 키, 사업·조직 단위 = 이름, 영역 = code 로 찾음. 사용 안 함 항목 포함, 비밀값·읽기 전용 설정·템플릿 연결 문서(`documentId`)·화면 순서(`sort_order`)는 안 옮김. 가져오기는 과정 CSV 와 같이 `dryRun=true` 미리보기만 받고(`import_job` `TEMPLATE`·`LIST`·`SETTING`) 적용은 `POST /api/admin/imports/{jobId}/apply`. 내용으로 형식 확인(JSON·format·version 아니면 `UNSUPPORTED_FILE_TYPE`), 파일 kind 와 다르면 400, 5MB. **파일에 없는 항목은 `MISSING`으로 알리기만 하고 그대로 둠**(끄지 않음). **템플릿이 쓰는 사업·영역이 지금 서버에 없으면 그 줄 오류**(`UNKNOWN_BUSINESS`·`UNKNOWN_AREA`, 「목록(lists)을 먼저 가져오세요」) → 적용 422. 그 밖의 줄 오류 `VALUE_REQUIRED` `INVALID_VALUE` `DUPLICATED_IN_FILE` `NAME_DUPLICATED`(영역 이름이 다른 code 와 겹침). 목록·설정은 파일에 값이 없으면(null·키 없음) 비교하지 않음. 적용은 저장한 원래 값으로 다시 판정한 뒤 관리 API 와 같은 서비스로 바꿈(템플릿 오프셋 등이 바뀌면 템플릿 수정과 같게 미완료 할 일 재계산 → `recalculatedTasks`, 새 템플릿은 등록 후 파일이 사용 안 함이면 끔), 목록은 사업 → 조직 단위 → 영역 순서. 관리 API 검사에 걸리면 전체를 되돌리고 422. 감사 로그는 `CONFIG_IMPORT`(대상 `IMPORT_JOB`) + 항목마다 `TEMPLATE_*`·`MASTER_*`·`SETTING_UPDATE` |

### 아직 논의 중
- **루트 `compose.yaml` 정리**: 루트 기본 실행은 Spring 통합 운영 구성이다. 최초 환경 파일·데이터 폴더 준비는 루트 `README.md`를 따른다. 기존 FastAPI는 `-f compose.fastapi.yaml`로 명시 선택한다. 운영 DB에는 호스트 포트가 없으므로 IntelliJ/호스트 bootRun의 개발 DB와 구분한다(`docs/SPRING_BACKEND.md`).
