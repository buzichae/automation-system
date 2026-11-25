# Spring 백엔드 실행·환경변수

과정·할 일·알림·사용자 관리와 물어보기 프록시를 맡는 Spring Boot 서버(`backend/` 의 Gradle 프로젝트)입니다. 같은 폴더의 `backend/README.md` 는 FastAPI 포털 문서이고, 이 문서는 Spring 만 다룹니다.

- Java 21, Spring Boot 4, PostgreSQL 16 + pgvector, Flyway
- 설정은 프로필 없이 **환경변수**로만 받습니다. `application.yaml` 이 `backend/.env`, 저장소 루트 `.env` 를 함께 읽습니다(없어도 됨)
- 비밀값(DB 비밀번호, 시험용 로그인 비밀번호, 웹훅 주소, API 키, 토큰)은 `.env` 나 배포 환경변수에만 넣습니다. 저장소·로그에 남기지 않습니다

## 실행

```bash
# 저장소 루트에서: 호스트 bootRun이 연결할 기존 개발 DB만 (127.0.0.1:5432)
docker compose --env-file .env -f compose.fastapi.yaml up -d db

# backend 폴더에서
./gradlew bootRun        # 실행 (시작할 때 Flyway 가 스키마 적용)
./gradlew test           # 전체 테스트 (Docker 필요: Testcontainers 가 테스트용 DB 를 따로 띄움)
./gradlew seed           # 예시 데이터 넣기 (업무 테이블이 비어 있어야 함)
./gradlew reseed         # 예시 데이터 지우고 다시 넣기 (개발·시연 환경 전용)
```

Docker 로 프론트·Spring·DB 를 함께 띄우는 방법은 [infra/README.md](../infra/README.md) 의 「Spring 로컬 포털 검증」을 봅니다.

루트 기본 `docker compose up`은 Spring 통합 운영 구성입니다. 그 DB는 호스트 포트를 열지 않으므로 IntelliJ/호스트의 `bootRun`용 DB와 구분합니다. 위 개발 DB를 쓸 때 호스트 실행 환경의 `DB_HOST=localhost`, `DB_PORT=5432`와 `.env`의 DB 이름·사용자·비밀번호를 맞춥니다.

## 환경변수

새 환경변수를 추가하면 이 표와 루트 `.env.example` 을 함께 고칩니다.

### DB

| 이름 | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `DB_HOST` | 선택 | `localhost` | PostgreSQL 주소. compose 안에서는 `db` |
| `DB_PORT` | 선택 | `5432` | PostgreSQL 포트 |
| `DB_NAME` | 선택 | `portal` | DB 이름 |
| `DB_USER` | 선택 | `portal` | DB 사용자 |
| `DB_PASSWORD` | **필수** | 없음 | DB 비밀번호 (비밀값) |

### 서버·로그인

| 이름 | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `SERVER_PORT` | 선택 | `8080` | Spring 이 듣는 포트 |
| `BASE_PATH` | 선택 | `/portal` | 접속 하위 경로. 프론트·프록시와 같은 값 |
| `AUTH_MODE` | 선택 | `test` | 로그인 방식. `test` 일 때만 시험용 로그인(이메일 + 공통 비밀번호)이 켜짐. 그 밖의 값이면 시험용 로그인이 꺼짐 (운영 측이 Google 로그인으로 바꿀 때) |
| `TEST_LOGIN_PASSWORD` | `AUTH_MODE=test` 면 **필수** | 없음 | 시험용 로그인 공통 비밀번호 (비밀값). 비어 있으면 모든 로그인 거부 |
| `SESSION_TIMEOUT` | 선택 | `4h` | 마지막 사용 뒤 이 시간이 지나면 로그아웃 (질의응답 41번) |
| `SESSION_MAX_AGE` | 선택 | `12h` | 계속 사용해도 로그인 뒤 이 시간이 지나면 다시 로그인 (질의응답 41번) |
| `SESSION_COOKIE_SECURE` | 선택 | `false` | HTTPS(프록시 뒤 포함)로 운영하면 `true` |
| `SERVER_FORWARD_HEADERS_STRATEGY` | 선택 | 일반 실행 `none` | Spring Boot 4.1의 전달 헤더 처리. 신뢰할 프록시 뒤의 HTTPS 운영 override는 `framework`로 지정하며 프록시가 외부 입력 헤더를 교체·제거해야 함 |

### 알림·공휴일

| 이름 | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `ALERT_CHANNEL` | 선택 | `DISCORD` | 메신저 채널. `DISCORD`(해커톤) · `SLACK`(운영) |
| `ALERT_WEBHOOK_URL` | 선택 | 없음 | 채널 웹훅 주소 (비밀값). 비어 있으면 알림을 보내지 않음 |
| `ALERT_SCHEDULER_ENABLED` | 선택 | `true` | 하루 1회 알림 스케줄러. 같은 웹훅을 쓰는 서버가 여럿이면(팀원 로컬 등) **한 곳만** `true` |
| `ALERT_DUE_SOON_DAILY` | 선택 | `true` | 마감 임박 알림을 매 영업일 보냄(운영 측 답변 11/17). `false`면 할 일마다 한 번만 |
| `HOLIDAY_API_KEY` | 선택 | 없음 | 공공데이터포털 특일 정보 API 서비스 키 (비밀값, 운영 키는 운영 측 발급). 비어 있으면 공휴일 자동 갱신 안 함, 수동 갱신은 502 |
| `HOLIDAY_SYNC_ENABLED` | 선택 | `true` | 공휴일 자동 갱신 (하루 1번, 실패하면 1시간 뒤 다시). 키가 없으면 켜져 있어도 돌지 않음 |

알림 보내는 시각·임박 기준 영업일 같은 업무 설정은 환경변수가 아니라 관리자 설정 화면(`/api/admin/settings`)에서 바꿉니다.

### 물어보기·문서 (NLP)

| 이름 | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `AI_SERVER_URL` | 물어보기를 쓰면 **필수** | 없음 | NLP 서비스 주소. compose 안에서는 `http://nlp:8765`. 비어 있으면 물어보기·문서 API 는 503 `NLP_UNAVAILABLE` |
| `NLP_SERVICE_TOKEN` | 물어보기를 쓰면 **필수** | 없음 | NLP 서버 간 토큰 (비밀값). NLP 와 같은 값 |
| `NLP_TIMEOUT` | 선택 | `30s` | NLP 응답을 기다리는 최대 시간. 넘으면 504 `NLP_TIMEOUT` |

### 그 밖

| 이름 | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `SEED_PATH` | 선택 | `../seed` | 예시 데이터(공용 더미 팩) 폴더. `backend/` 기준 상대 경로. 컨테이너에서는 `/seed` 처럼 마운트한 경로 |
| `TZ` | 선택 | 없음 | 컨테이너 시간대. `Asia/Seoul` 권장 (마감·알림 계산은 코드에서 KST 로 고정이라 없어도 결과는 같음) |
| `JAVA_TOOL_OPTIONS` | 선택 | 없음 | JVM 옵션. 메모리 설정은 아래 「메모리」 |

## 메모리

운영 Mac 은 메모리 8GB 이고 DB·NLP·프록시가 함께 돕니다 (운영 측 추가 답변: 서비스별 메모리 상한과 권장값을 설정값으로). Spring 은 아래 두 값으로 정합니다.

| 설정 | 권장값 | 어디에 |
|---|---|---|
| 컨테이너 메모리 상한 | `1g` | `infra/compose.spring-local.yaml`의 `spring.mem_limit` (`SPRING_LOCAL_MEMORY_LIMIT`으로 변경) |
| `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError` | `spring` 서비스 환경변수 |
| 재시작 정책 | `restart: unless-stopped` | `infra/compose.spring-local.yaml`의 `spring.restart` |

- `MaxRAMPercentage=70`: 힙을 컨테이너 상한의 70%(1GB 면 약 700MB)까지 씁니다. 나머지 약 300MB 는 클래스 정보(Metaspace)·스레드·JIT 코드 캐시 몫입니다
- `ExitOnOutOfMemoryError`: 메모리가 모자라면 어중간하게 살아 있지 않고 바로 종료합니다. 위 재시작 정책과 함께 써야 자동으로 다시 뜹니다
- `JAVA_TOOL_OPTIONS` 는 JVM 이 스스로 읽는 환경변수라 `infra/Dockerfile.spring` 을 고치지 않아도 적용됩니다. 시작할 때 `Picked up JAVA_TOOL_OPTIONS: ...` 한 줄이 찍히면 적용된 것입니다
- **컨테이너 상한 없이** 실행하면 JVM 이 호스트 메모리(8GB)를 기준으로 계산하므로, 그때는 `-Xmx700m -XX:+ExitOnOutOfMemoryError` 처럼 힙을 직접 정합니다
- 메모리를 많이 쓰는 요청: 문서 업로드는 본문을 메모리에 올려 NLP 로 넘깁니다(한 건 최대 21MB). 과정 CSV 가져오기는 파일 5MB 까지입니다. 둘 다 위 값에서 여유가 있습니다
- **측정 결과 (2026-11-18, 개발 PC)**: 과정 300개·할 일 2만 건에서 k6 로 동시 사용자 100명까지 부하를 줘도 Spring 컨테이너 최대 545MiB(상한의 53%)라 `1g` 로 충분합니다. 병목은 메모리가 아니라 DB CPU 입니다(`backend/perf/RESULT.md`). 운영 Mac 에서 `docker stats` 로 다시 보고, 상한의 80% 를 자주 넘으면 `1.5g` 로 올립니다

로컬 `./gradlew bootRun` 은 따로 설정하지 않아도 됩니다.
