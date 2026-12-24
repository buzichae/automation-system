# 업무 자동화 시스템

인턴십에서 진행한 5인 팀 프로젝트를 포트폴리오용으로 복사한 저장소입니다.

- 담당: Spring Boot 백엔드 (`backend/src`), API 81개 개발
- 제 커밋: `dev` 브랜치의 `buzichae`

교육 운영 업무관리 포털입니다. 과정을 등록하면 해야 할 일이 마감일과 함께 자동으로 생기고, 담당자 완료 → 리더 확인 → 메신저 알림까지 한 흐름으로 이어집니다. 업무 기준은 장비 안에서 실행되는 물어보기(PDF·등록 답변 검색)로 찾습니다.

## 기능 목록

기능 번호는 운영 측 요구사항 명세서 기준입니다.

| 번호 | 기능 | 구현 내용 |
|---|---|---|
| F01 | 로그인·승인 대기 | 시험용 로그인, 처음 보는 이메일은 승인 대기, 비활성 계정 거부, 허용 도메인 검사 |
| F02 | 역할·권한 | 담당자·리더·관리자, 서버 서비스 계층에서 권한 검사 |
| F03 | 과정 등록·담당 배정 | 과정 등록 시 할 일 생성, 영역별 담당자 배정, 삭제 시 처리 기록이 있으면 보관 |
| F04 | 할 일 템플릿 | 기준일 4종(시작일·종료일·월 주기 끝·상시), 장기·단기 오프셋 |
| F05 | 할 일 자동 생성·영업일 마감 | 쉬는 날이면 앞 영업일로 당기고 사유 표시 |
| F06 | 완료·메모·취소 | 완료(메모), 상시 업무 메모, 한 단계 위 역할만 완료 취소 |
| F07 | 리더 확인 | 단건·일괄 확인, 확인 범위 판정 |
| F08 | 담당자 홈 | 기한 지남·임박·확인 대기·확인 필요 건수와 할 일 목록 |
| F09 | 리더 홈 | 확인 대기, 과정별 진행률, 처리 기록 |
| F10 | 물어보기 1차 | 등록 답변 또는 후보 3개, 답 없음 표시 |
| F11 | 안드로이드 앱 | 운영 측 답변으로 제외 (API는 웹·앱 공용) |
| F12 | 월 주기·재계산 | 일정 변경 시 미완료만 재계산, 완료 건은 「확인 필요」 표시 |
| F13 | 공휴일 갱신 | 특일 정보 API로 올해·내년 자동 갱신, 회사 휴무일 관리 |
| F14 | 메신저 묶음 알림 | 사람마다 하루 1통, 디스코드·슬랙 웹훅 |
| F15 | 문서 업로드·뷰어 | PDF 업로드(16MB 이하), 사이트 안에서 열람 |
| F16 | 문서 구절 검색 | 문서명·쪽과 함께 구절 제시 |
| F17 | 물어보기 관리 | 의도·예시 질문·답변 관리, 답 없는 질문 처리 |
| F18 | 사업 전환 | 사업을 골라 그 사업의 과정·할 일만 보기 |
| F19 | 감사 로그·백업 | 주요 처리 감사 로그, 암호화 백업·복구 스크립트 |
| F22 | 개인정보 경고 | 질문 속 개인정보 번호 패턴 차단과 경고 |
| F24 | 과정 일괄 가져오기 | CSV 미리보기 → 적용, 줄별 오류·변경 내역 |
| F25 | 연동 API·서비스 토큰 | 토큰 발급·폐기, 과정 요약 API, 호출 기록 |
| F26 | 설정 내보내기·가져오기 | 기준 정보·템플릿·설정을 JSON으로 옮기기 |
| F27 | 리더 범위 유형·전체 공개 조직 | 조직 단위 리더·영역 리더, 전체 공개 조직 |

화면 사용법은 관리자 매뉴얼(`docs/ADMIN_MANUAL.md`)에 정리합니다.

## Spring 통합 서비스 실행

루트 `compose.yaml`이 `infra/compose.production.yaml`을 불러옵니다. 루트에서 기본 Compose 명령을 실행하면 프론트·Nginx·Spring·NLP·PostgreSQL이 선택됩니다. 두 진입점은 같은 Compose 프로젝트와 데이터 경로를 사용합니다. Docker Compose 2.24.4 이상이 필요합니다.

최초 준비 시 `.env`가 없다면 `infra/production.env.example`을 `.env`로 복사하고 `local-data/production/postgres`, `local-data/production/nlp` 폴더를 만듭니다. `.env`의 `DB_PASSWORD`, `NLP_SERVICE_TOKEN`, `TEST_LOGIN_PASSWORD`를 설정한 뒤 저장소 루트에서 실행합니다. 실제 값은 Git에 올리지 않습니다.

```sh
docker compose config --quiet
docker compose up -d --build --wait --wait-timeout 650
docker compose ps
```

기본 접속은 `http://127.0.0.1:3080/portal/login`입니다. `PORTAL_DATA_DIR`의 상대 경로는 불러오는 파일이 있는 `infra/` 기준입니다. 기본값 `../local-data/production`은 저장소 루트의 데이터 폴더를 뜻합니다.

기존 `.env`는 덮어쓰지 않습니다. 이전 FastAPI용 `.env`에는 `PORTAL_DATA_DIR`·시험용 비밀번호 등이 없을 수 있으므로 [운영 환경변수 안내](infra/PRODUCTION_GUIDE.md)에 맞게 준비합니다. 이미 `.env.production`을 사용하는 환경은 파일을 복사하거나 바꾸지 않고 다음처럼 실행합니다.

```sh
docker compose --env-file .env.production up -d --build --wait --wait-timeout 650
```

기존 `--env-file .env.production -f infra/compose.production.yaml` 명령도 유지됩니다. HTTPS 추가 구성과 백업·이전은 [운영용 준비·실행 안내](infra/PRODUCTION_GUIDE.md)의 명시적인 파일 선택을 따릅니다.

새 저장소에는 스키마와 빈 NLP 지식만 만들고 업무 예시는 자동 입력하지 않습니다. 기존 개발 데이터의 이전은 별도 백업·복원으로 진행합니다. HTTPS, 운영 측 인증 연계, 실제 Mac·부팅 복구 검증은 배포 안내의 후속 항목입니다.

- [관리자 매뉴얼 (화면 사용법)](docs/ADMIN_MANUAL.md)
- [개발용 Spring·NLP·프록시 실행](infra/README.md)
- [운영 측 배포·검증 인계](infra/OPERATOR_HANDOFF.md)
- [Spring 백엔드·환경변수·메모리](docs/SPRING_BACKEND.md)
- [Spring 백엔드 API](docs/SPRING_API.md)
- [Spring 백엔드 의존성 라이선스](docs/SPRING_DEPENDENCIES.md)
- [Spring·NLP 의존성 취약점 CI와 수동 검사](infra/DEPENDENCY_AUDIT_GUIDE.md)
- [NLP 모듈·검색 검증](nlp/README.md)

## 사용 스택

| 구분 | 사용 기술 |
|---|---|
| 백엔드 | Spring Boot 4.1.2, Java 21, Gradle, Spring Security, Spring Data JPA, spring-session-jdbc, Flyway |
| 프론트엔드 | React 19, TypeScript, Vite, Tailwind CSS 4, shadcn/ui(Radix UI), TanStack Query, Zustand, React Router, MSW, oxlint |
| NLP | Python, intfloat/multilingual-e5-small(장비 안에서 실행, 외부 AI API 없음), SQLite |
| 인프라 | Docker Compose, Nginx, PostgreSQL 16 + pgvector, GitHub Actions, OSV-Scanner, GnuPG(백업 암호화) |
| 테스트 | JUnit 5, Testcontainers, JaCoCo, k6(부하 시험), Python unittest |
| 외부 연동 | 공공데이터포털 특일 정보 API(공휴일), 디스코드·슬랙 웹훅(알림) |

```
브라우저 → Nginx(웹 화면 + /portal 프록시) → Spring → PostgreSQL
                                           └→ NLP(물어보기·문서, 서비스 토큰으로 호출)
```

## 환경변수

`infra/production.env.example`을 `.env`로 복사해 씁니다. 실제 값은 Git에 올리지 않습니다. 전체 목록과 기본값은 [운영 환경변수 안내](infra/PRODUCTION_GUIDE.md), Spring 설정은 [Spring 백엔드 안내](docs/SPRING_BACKEND.md)에 있습니다.

| 변수 | 필수 | 설명 |
|---|---|---|
| `DB_PASSWORD` | 필수 | PostgreSQL 비밀번호 |
| `NLP_SERVICE_TOKEN` | 필수 | Spring이 NLP를 호출할 때 쓰는 내부 토큰 |
| `TEST_LOGIN_PASSWORD` | 필수 (`AUTH_MODE=test`) | 시험용 로그인 공용 비밀번호 |
| `PORTAL_DATA_DIR` | 선택 | DB·PDF·NLP 데이터 폴더. 기본 `../local-data/production` (`infra/` 기준) |
| `PORTAL_HTTP_PORT` | 선택 | 호스트에 여는 포트. 기본 3080 (127.0.0.1) |
| `BASE_PATH` | 선택 | 접속 경로. 기본 `/portal` |
| `DB_NAME`, `DB_USER` | 선택 | DB 이름·계정. 기본 `portal_spring` |
| `AUTH_MODE` | 선택 | 로그인 방식. 기본 `test` |
| `SESSION_TIMEOUT`, `SESSION_MAX_AGE` | 선택 | 로그인 유지 시간. 기본 4h, 12h |
| `SESSION_COOKIE_SECURE` | 선택 | HTTPS에서 `true` |
| `NLP_TIMEOUT` | 선택 | NLP 호출 제한 시간. 기본 30s |
| `PORTAL_PUBLIC_HOST`, `PORTAL_HTTPS_PORT` | 선택 | HTTPS 구성 시 주소와 포트 |
| `DB_MEMORY_LIMIT`, `SPRING_MEMORY_LIMIT`, `NLP_MEMORY_LIMIT`, `FRONTEND_MEMORY_LIMIT` | 선택 | 서비스별 메모리 상한. 기본 1g, 1g, 3g, 256m |
| `ALERT_CHANNEL` | 선택 | 알림 채널 `DISCORD` 또는 `SLACK` |
| `ALERT_WEBHOOK_URL` | 선택 | 알림 웹훅 주소. 비우면 알림을 보내지 않음 |
| `ALERT_SCHEDULER_ENABLED` | 선택 | 하루 한 번 알림 실행 |
| `ALERT_DUE_SOON_DAILY` | 선택 | `true`면 임박 알림을 매 영업일, `false`면 할 일마다 한 번만 |
| `HOLIDAY_API_KEY` | 선택 | 공공데이터포털 특일 정보 API 키. 비우면 공휴일 자동 갱신 안 함 |
| `HOLIDAY_SYNC_ENABLED` | 선택 | 공휴일 자동 갱신 사용 |

## API 목록

엔드포인트 86개를 [Spring 백엔드 API](docs/SPRING_API.md)에 정리했습니다. 모든 경로는 `/portal/api` 아래에 있습니다.

| 묶음 | 내용 |
|---|---|
| [로그인](docs/SPRING_API.md#1-로그인-auth) | 로그인·로그아웃, 내 정보 |
| [할 일](docs/SPRING_API.md#2-할-일-task) | 목록·상세, 완료·취소·메모, 리더 확인, 확인 필요 해결, 담당자·리더 홈 |
| [과정](docs/SPRING_API.md#3-과정-course) | 조회, 등록·일정 변경·담당자 변경·삭제·복원, CSV 가져오기 |
| [템플릿](docs/SPRING_API.md#4-템플릿-template) | 할 일 템플릿 등록·수정·사용 안 함 |
| [사용자](docs/SPRING_API.md#5-사용자-user) | 가입 승인·거절, 등록, 활성·비활성 |
| [기준 정보·공휴일](docs/SPRING_API.md#6-기준-정보공휴일-master) | 사업·영역·조직 단위, 휴무일 |
| [관리자 설정](docs/SPRING_API.md#7-관리자-설정감사-로그설정-이전-admin-importer) | 설정, 테스트 알림, 감사 로그, 설정 내보내기·가져오기 |
| [연동 API](docs/SPRING_API.md#8-연동-api-integration) | 서비스 토큰 발급·폐기, 과정 요약, 호출 기록 |
| [물어보기·문서](docs/SPRING_API.md#9-물어보기문서-nlp로-넘김-ask) | 질문, 문서 업로드·열람, 지식 관리 (NLP로 전달) |

## 클라우드 산출물

담당: **이동제**. Docker Compose 통합 실행, 배포·백업·복구, HTTPS 프록시 구성, CI, 운영 관찰과 보안 점검을 맡았습니다. 명세의 클라우드 제출 산출물인 **배포 가이드·백업 스크립트·보안 점검 결과**와 운영 인계 자료는 아래에서 확인할 수 있습니다.

| 산출물 | 파일 | 내용 |
|---|---|---|
| 통합 실행 구성 | [루트 Compose](compose.yaml), [운영 Compose](infra/compose.production.yaml) | PostgreSQL·Spring·NLP·Nginx 프론트 네 서비스를 함께 실행. 호스트 일반 폴더에 데이터 저장, 서비스별 메모리 상한·헬스체크·재시작 정책 설정 |
| 배포 가이드 | [운영 구성·환경변수](infra/PRODUCTION_GUIDE.md), [Mac·HTTPS 연결](infra/MAC_HTTPS_GUIDE.md) | 최초 준비, 실행·정지, 포트·메모리 설정, TLS 프록시 뒤 동작과 쿠키·인증 점검 |
| 백업 스크립트·복구 절차 | [통합 백업 스크립트](infra/scripts/backup-spring-portal.sh), [백업·복구 가이드](infra/BACKUP_RESTORE_GUIDE.md), [Mac 일일 예약](infra/MAC_BACKUP_GUIDE.md) | PostgreSQL 덤프·NLP SQLite·등록 PDF 통합 암호화 백업, 실패 시 기존 백업 보존, 별도 빈 대상 복구와 매일 09:30 예약 설정 |
| 보안 점검 결과 | [통합 보안 점검 보고서](infra/SECURITY_REVIEW.md) | OWASP Top 10 대응표와 인증·세션·권한·업로드·비밀값·네트워크 등 17개 점검 항목의 근거와 남은 조치 |
| 운영 관찰 | [서비스 로그 14일 보관](infra/LOG_RETENTION_GUIDE.md), [Mac/Linux 디스크·Slack 경고](infra/README.md#maclinux-디스크-사용량-검사) | 네 서비스 로그의 호스트 수집·조회·보관 정리, 디스크 경고 기준·반복 억제·Mac 자동 실행 설정 |
| 재시작 복구 | [Mac 로그인 후 포털 복구](infra/MAC_STARTUP_GUIDE.md) | 승인된 Docker context의 기존 네 컨테이너 시작과 healthy 대기, 실행 상태·마지막 성공 시각 기록 |
| 장비 이전·업데이트 | [이전 절차서](infra/MIGRATION_GUIDE.md), [데이터 보존 업데이트](infra/UPGRADE_GUIDE.md) | 기존 데이터 백업, 별도 대상 복구·비교·전환, 버전 갱신과 실패 시 복귀 절차 |
| CI·의존성 검사 | [CI 워크플로](.github/workflows/ci.yml), [Spring 테스트·빌드](.github/workflows/spring-backend.yml), [의존성 검사 안내](infra/DEPENDENCY_AUDIT_GUIDE.md) | 프론트 lint·빌드·audit, NLP 테스트·패키지, Compose·운영 스크립트 검사, Spring 테스트·빌드, Spring 의존성과 NLP ARM64·x64 의존성 취약점 검사 |
| 운영 측 인계 | [운영 배포와 검증 인계](infra/OPERATOR_HANDOFF.md) | 운영 입력값·설정 시작값·적용 순서·담당자와 실제 장비 검증 결과 기록표 |

### 백업과 디스크 경고 설정

아래 항목은 **호스트 스크립트·예약 작업용 설정**입니다. 위 서비스 환경변수 표의 Compose `--env-file`만으로 호스트 작업에 자동 전달되지 않습니다. 실제 경로·공개키 지문·Webhook은 각 가이드에 따라 비공개 실행 환경에서 준비합니다.

| 설정 | 용도·기본값 |
|---|---|
| `BACKUP_DIR` | 백업 전용 폴더의 절대 경로. 운영은 Mac의 Drive 동기화 폴더, 로컬 시험은 별도 일반 폴더 |
| `BACKUP_GPG_RECIPIENT` | 운영 측과 대조한 백업 암호화용 공개키의 전체 지문 |
| `BACKUP_RETENTION_DAYS` | 기본 `14`일. 새 백업 성공 후 이 도구가 만든 기한 지난 백업만 정리 |
| `DISK_ALERT_SLACK_WEBHOOK_URL` | 디스크 경고 전용 호스트 환경변수. 업무 알림용 `ALERT_WEBHOOK_URL`과 별도이며 저장소에 기록하지 않음 |
| 디스크 검사 `--path`, `--threshold`, `--cooldown-hours` | 실제 데이터 파일시스템 경로, 기본 사용률 `80`%, 반복 경고 억제 `6`시간 |

09:30·백업 보관 14일·디스크 80%는 팀이 정한 설정값이며 명세가 지정한 숫자는 아닙니다. 서비스 로그 최소 14일 보관은 별도의 로그 수집기로 처리합니다. Drive에는 생성된 백업 파일을 동기화하며 실행 중인 DB·NLP 원본 폴더를 직접 동기화하지 않습니다.

### 검증 결과와 운영 인계 범위

- **통합 실행·데이터 보존**: 2026-11-25 Windows Docker Desktop의 Linux 컨테이너에서 루트 Compose의 네 서비스 healthy, 로그인·할 일 목록·문서 업로드·PDF 열람을 확인했습니다. 네 컨테이너 재생성 후 DB·NLP·PDF와 로그인 세션 유지도 확인했습니다 ([실행 기록](infra/PRODUCTION_GUIDE.md#루트-compose-실제-기동-재검증--2026-11-25)).
- **HTTPS·백업 및 복구**: 2026-11-23 격리 환경에서 TLS 프록시 뒤 인증·쿠키·CSRF·PDF 접근 통제를 확인했고, 암호화 백업을 별도 빈 대상에 복구해 PostgreSQL 35개·NLP 5개 테이블과 PDF를 비교했습니다 ([HTTPS 가이드](infra/MAC_HTTPS_GUIDE.md), [복구 기록](infra/BACKUP_RESTORE_GUIDE.md#실제-암호화복구-리허설--2026-11-23)).
- **보안 점검**: 2026-11-25 보고서 기준 17개 항목 중 확인 7개·부분 확인 9개·보완 필요 1개입니다. 같은 날짜 기록의 Git 비밀값 패턴 검사와 Spring/NLP 의존성 취약점 검사는 탐지 0건이며, 검사 범위와 한계는 보고서를 따릅니다.
- **운영 측 적용 대기**: 실제 M1·8GB Mac의 CI 동시 부하, 외부 도메인·HTTPS, Colima 준비·재부팅 복구, 상시 로그 수집·14일 보관, 디스크 경고 수신, 09:30 예약·Drive 장비 밖 복사와 빈 Mac 전체 복구 시간은 운영 측 확인 항목입니다. Mac 예약·기동 도구는 생성기·실행기와 가이드를 준비한 상태이며 실제 Mac 설치·검증 완료를 뜻하지 않습니다 ([운영 결과 기록표](infra/OPERATOR_HANDOFF.md#운영-결과-기록표)).

## AI 활용 기록

| 직무 | 도구 | 활용 |
|---|---|---|
| 백엔드 | Claude Code | 팀 기준 문서(명세서·질의응답·업무 규칙)를 `backend/CLAUDE.md`에 정리해 같은 규칙으로 작업. 명세서에 없는 동작은 임의로 정하지 않고 표시한 뒤 확인. 결과는 테스트와 코드 리뷰로 확인 |
| 프론트엔드 | Claude Code | 작업마다 요청·한 일·검증·실수를 개인 작업 기록(AI_LOG)에 남김. 결과는 목 모드와 실제 도커 환경에서 화면별로 확인 |
| NLP | Aside AI | 코드 검토, 테스트 작성, 실제 로컬 모델 결과 대조. 서비스 답변 생성에는 쓰지 않음 |
| 클라우드 · 이동제 | Codex | Compose·CI·백업 및 운영 스크립트 작성, 코드 검토, 보안 점검과 배포·복구·운영 인계 문서 정리. 결과는 격리 Docker 실행·회귀 검사·CI로 확인하고 실제 Mac 적용·미검증 항목은 운영 인계 기록으로 구분 |

## 남은 이슈

- **운영 장비 검증**: 성능, HTTPS, 자동 기동, 로그 보관, 복구 시간은 개발 PC의 격리 환경에서 검증했습니다. 운영 Mac(Apple Silicon, 8GB)에서 다시 확인해야 합니다 ([운영 측 배포·검증 인계](infra/OPERATOR_HANDOFF.md)).
- **로그인**: 시험용 로그인만 있습니다. Google 로그인은 운영 측이 로그인 모듈을 바꿔 끼워 연결합니다.
- **API 자동 문서**: springdoc 자동 문서와 관리자 전용 열람은 적용하지 않았고, 코드와 대조한 정리본으로 대신했습니다 ([보안 점검](infra/SECURITY_REVIEW.md) S15).
- **물어보기**: 스캔 PDF는 OCR하지 않아 구절 검색에서 빠지고, 개인정보 탐지는 일부 번호 형식만 다룹니다. 업무 담당자 검수 뒤 검수용 30문항 평가와 운영 Mac 응답 속도 측정이 남았습니다.
- **프론트 테스트**: 단위·E2E 자동 테스트가 없어 화면 흐름은 수동 점검에 의존합니다.
- **권장 기능**: 필수 기능에 집중해 권장 기능은 대부분 구현하지 않았습니다. 공지 화면은 준비 중입니다.
- **문서 삭제**: 업로드한 PDF를 지우는 기능이 없습니다.

## 기존 FastAPI 물어보기 포털

기존 인증·물어보기 구성은 `compose.fastapi.yaml`로 옮겼습니다. 이 구성을 사용할 때만 파일을 명시합니다. 기존 프로젝트·데이터가 Spring으로 자동 이전되지 않습니다.

React 포털 화면과 인증 백엔드가 로컬 NLP 서비스에 연결됩니다. 회사 Google 인증 설정이 없으면 명시적으로 중단하고, 개발 전용 합성 인증과 구분합니다.

- [실행·환경변수·Google 설정](docs/PORTAL_SETUP.md)
- [프론트엔드 화면](frontend/README.md)
- [백엔드 API·인증](backend/README.md)
- [Spring 백엔드 실행·환경변수·메모리](docs/SPRING_BACKEND.md)
- [NLP 모듈·검색 검증](nlp/README.md)
- [통합 의존성](docs/PORTAL_DEPENDENCIES.md)

기존 구성의 첫 준비는 `python scripts/init_portal.py`, 실행은 `docker compose --env-file .env -f compose.fastapi.yaml up --build`입니다. 이 초기화 스크립트는 Spring 준비용이 아닙니다. 실제 Google 로그인에는 팀의 웹 OAuth 클라이언트와 허용 도메인 설정이 필요합니다.

이 연결은 물어보기·문서·관련 지식관리/승인 범위입니다. 과정·할 일·Android 앱을 포함한 전체 포털 완성이나 운영 Mac 검증을 뜻하지 않습니다.
