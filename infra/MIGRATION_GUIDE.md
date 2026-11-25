# 장비 이전 절차서 — Spring 통합 운영 구성

갱신일: 2026-11-25. 명세 「클라우드 → 복구와 이전」의 장비 이전 절차서다. PostgreSQL 업무 DB와 NLP SQLite·PDF를 함께 옮긴다. 11월 4일 DB 전용 초안을 대체하며, **문서 갱신은 실제 빈 Mac 복구 리허설 완료 기록이 아니다.**

명령은 해당 장비의 저장소 루트에서 **Bash**로 실행한다. Windows는 Git Bash를 사용한다. 루트 `compose.yaml`도 Spring 운영 구성을 불러오지만, 아래에서는 환경·대상을 고정하도록 운영 파일을 명시한다. 기존 FastAPI는 `compose.fastapi.yaml`로 분리했다. 개발 DB/NLP 폴더를 대상에 재사용하지 않는다.

## 1. 이전 대상과 준비물

| 항목 | 이전 전 확인·기록 |
| --- | --- |
| 코드·이미지 | 출발 커밋, 이미지 ID/RepoDigest, PostgreSQL 16·pgvector 버전, 대상 CPU 지원 |
| 장비 | 출발/대상 OS·CPU·메모리, Mac Colima 프로필, Docker context, Compose 2.24.4 이상 |
| 접속 | 외부 HTTPS 주소·BASE_PATH·프록시 업스트림·루프백 포트 |
| 데이터 | 서로 다른 원본/대상의 절대 경로, DB 업무 건수·기록, NLP 지식·PDF 수와 해시 |
| 백업 | 암호화 파일명·SHA-256, 실제 장비 밖 복사본, 승인된 복호화 환경 |
| 별도 준비 | 비밀 환경 설정, 모델 ID/revision·준비 방법, 예약 작업 이름·등록 경로 |

통합 백업은 `postgres.dump`와 `nlp-state.tar.gz`다. 뒤의 묶음에는 `knowledge.sqlite3`와 등록 PDF의 `uploads/`가 있다. 환경 파일·비밀번호·서버 토큰·GPG 키·모델/벡터 캐시·서비스 로그는 포함하지 않는다. 범위는 [백업 안내](BACKUP_RESTORE_GUIDE.md)를 따른다.

개인키는 운영 측이 장비 밖에서 관리한다. 승인된 복구 환경에서 복호화하고 키를 앱 폴더/저장소에 복사하지 않는다. 별도 장비에서 복호화했다면 평문 복구 자료 전달·임시 보관에도 승인된 경로를 사용한다.

AMD64 이미지를 ARM64 Mac에 그대로 적재하거나 PostgreSQL 데이터 디렉터리를 OS/CPU 사이에 직접 복사하지 않는다. 대상에 맞는 코드·이미지를 준비하고 논리 덤프를 복원한다. [PostgreSQL 16 복원 문서](https://www.postgresql.org/docs/16/app-pgrestore.html)

## 2. 원본 선택·사전 기록

원본 장비의 실제 운영 엔진과 프로젝트를 확인한다. Docker context는 확인한 이름을 입력한다. 기존 프로젝트명·환경 파일·추가 Compose 파일이 다르면 배열을 맞춘다. HTTP 격리 검증일 때만 HTTPS 파일을 뺀다.

```bash
set -euo pipefail
umask 077
read -r -p '원본 운영 Docker context: ' DOCKER_CONTEXT
export DOCKER_CONTEXT
production=(--env-file "$PWD/.env.production" -p ax-portal-production \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml")
git status --short
git rev-parse HEAD
docker context show
docker compose "${production[@]}" config --quiet
docker compose "${production[@]}" ps --all
docker compose "${production[@]}" images
docker compose "${production[@]}" exec -T db postgres --version
```

`config` 전체 출력에는 비밀값이 있으므로 공유하지 않는다. 미정리 수정이 있으면 강제로 체크아웃하지 않는다. 비교용 업무 건수는 다음처럼 읽는다. 건수만으로 내용 동일성을 증명할 수 없으므로 중요한 기록·지식 내용과 파일도 승인된 로컬 비교 방법으로 확인한다.

```bash
docker compose "${production[@]}" exec -T db sh -c \
  'exec psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -At' <<'SQL'
SELECT 'users', count(*) FROM app_user;
SELECT 'courses', count(*) FROM course;
SELECT 'tasks', count(*) FROM task;
SELECT 'completion_logs', count(*) FROM completion_log;
SQL
```

NLP는 SQLite 무결성·지식 내용, 등록 PDF 수·SHA-256을 백업 시점 기준으로 기록한다. WAL 누락을 피하기 위해 실행 중 SQLite 본체 파일을 단순 복사하지 않고 기존 백업의 온라인 스냅샷을 사용한다. 개인정보 본문은 제출 자료에 넣지 않는다.

## 3. 쓰기 중지·통합 백업

운영 프록시를 점검 상태로 전환하고 관리자·연동 클라이언트의 쓰기도 중지한다. 자동 백업 예약 작업은 이 수동 백업과 겹치지 않게 일시 중지하고 기존 등록 내용을 기록한다. Windows의 기존 09:30 백업 시각은 사용자가 정한 값이며 명세가 고정한 시각은 아니다.

```bash
# Spring의 업무 알림·공휴일 갱신도 함께 멈춘다. DB/NLP는 백업에 사용한다.
docker compose "${production[@]}" stop frontend spring
```

이미 시작된 NLP 문서 추출/색인이 끝났는지 확인하고 직접 NLP에 쓰는 다른 클라이언트도 중지한다. 작업이 남아 있으면 두 저장소가 같은 업무 시점이라고 판단하지 않는다. 공개키 지문을 운영 측과 대조한 뒤 백업한다.

```bash
read -r -p '원본 전용 백업 폴더 절대 경로: ' BACKUP_DIR
read -r -p '승인된 GPG 공개키 전체 지문: ' BACKUP_GPG_RECIPIENT
export BACKUP_DIR BACKUP_GPG_RECIPIENT
export BACKUP_RETENTION_DAYS=14
bash infra/scripts/backup-spring-portal.sh "${production[@]}"
```

출력된 **이번 백업의 정확한 파일명**과 SHA-256을 기록한다. 가장 최근 파일이라는 이유만으로 다른 백업을 고르지 않는다. 승인된 장비 밖 저장소로 복사한 뒤 실제 원격 복사본의 크기·해시를 대조한다. 로컬 동기화 폴더에 파일이 생긴 것만으로 완료 처리하지 않는다.

원본 DB/NLP도 멈출 때는 백업 성공 확인 후 `docker compose "${production[@]}" stop db nlp`를 사용한다. [로그 마지막 수집 절차](LOG_RETENTION_GUIDE.md#계획된-컨테이너-교체삭제-전)에 따라 수집기를 중지하고 정지한 네 컨테이너의 로그를 수집한다. 원본 컨테이너·이미지·데이터·백업은 대상 검증이 끝날 때까지 보존한다.

## 4. 대상의 빈 운영 환경 준비

대상 Mac의 Colima·Docker·Compose, 공유 경로와 UID/GID는 [Mac·HTTPS 안내](MAC_HTTPS_GUIDE.md)를 따른다. 출발과 호환되는 승인 커밋으로 준비한다. 같은 context 이름을 써도 장비가 다르면 다른 엔진이므로 대상 장비 자체도 확인한다.

새 환경 파일(예: `.env.restore-rehearsal`)에 다음을 설정한다. 기존 환경 파일을 예시 파일로 덮어쓰지 않는다.

| 값 | 대상 설정 |
| --- | --- |
| `PORTAL_DATA_DIR` | 새 절대 경로. postgres와 nlp/state에 기존 내용이 없어야 함 |
| DB·인증 설정 | 승인한 DB 이름/사용자, 실제 비밀번호, 시험용 로그인 설정을 별도 준비 |
| `NLP_SERVICE_TOKEN` | 대상 Spring·NLP에 같은 값. 출발 비밀값을 공개하지 않음 |
| 접속 설정 | 최종 BASE_PATH, 승인된 검증 HTTPS 주소, 루프백 포트 |
| `LOCAL_UID`, `LOCAL_GID` | 대상 NLP 데이터 폴더 소유자 |
| `ALERT_SCHEDULER_ENABLED`, `HOLIDAY_SYNC_ENABLED` | 복구 검증 동안 **false** |
| Webhook·공휴일 API 키 | 리허설에서는 실제 전송/외부 변경을 막도록 비워 둠 |

```bash
set -euo pipefail
umask 077
read -r -p '대상 Docker context: ' DOCKER_CONTEXT
export DOCKER_CONTEXT
restore_compose=(--env-file "$PWD/.env.restore-rehearsal" -p ax-portal-restore-rehearsal \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml")
docker compose "${restore_compose[@]}" config --quiet
```

## 5. 빈 대상 복원·시간 측정

[빈 운영 구성 복원](BACKUP_RESTORE_GUIDE.md#빈-운영-구성에-복구)을 수행한다. 그 안내의 `restore_compose`도 **위와 동일한 환경 파일·프로젝트·HTTPS 파일**로 맞춘다. 복호화 키를 쓰는 환경과 실제 Docker 복구 대상을 혼동하지 않는다.

순서는 **빈 DB만 시작 → 업무 테이블 0개 확인 → 덤프 단일 트랜잭션 복원 → 정지된 NLP의 빈 state에 SQLite/PDF 배치 → 전체 기동**이다. Spring이 먼저 Flyway 스키마를 만들었다면 그 대상에 덤프를 반복 복원하지 말고 중단한다. 기존 폴더를 지우지 않고 새 빈 대상을 준비한다.

명세의 시간 기록은 아래 경계로 남긴다. DB 복원 시간만 전체 복구 시간으로 제출하지 않는다.

| 측정 | 경계 |
| --- | --- |
| 준비 시작 | 빈 장비의 런타임·코드·비밀 설정·이미지/모델 준비 시작 |
| 복원 시작 | 백업/키 준비 후 복호화·빈 DB/파일 복원 시작 |
| 서비스 검증 완료 | 네 서비스 정상 + 데이터·권한·PDF·검색·접속 확인 완료 |
| 복구 소요 시간 | 복원 시작부터 서비스 검증 완료까지 |
| 준비 포함 전체 시간 | 준비 시작부터 서비스 검증 완료까지 |
| 실제 중단 시간 | 원본 쓰기 중지부터 대상 사용자 이용 재개까지 |

각 경계에서 `date -u '+%Y-%m-%dT%H:%M:%SZ'`와 `date +%s`를 기록하면 UTC 시각과 초 단위 차이를 남길 수 있다. 장비 간 시계를 동기화하고 표시 시간대를 명시한다. 이미지/모델을 미리 준비했다면 전체 측정에서 제외된 범위도 적는다.

## 6. 검증·전환

- 서비스 healthy·Flyway 상태, DB 주요 건수/처리 이력, SQLite 무결성·지식 내용·등록 PDF 수/해시를 백업 시점과 비교한다.
- 외부 HTTPS·전체 하위 경로의 화면/정적 파일·세션·로그인/로그아웃, 문서 목록/PDF 200·Range 206, Q&A/문서 구절 검색을 확인한다. [HTTPS 점검 도구](MAC_HTTPS_GUIDE.md#외부-주소-점검)를 사용할 수 있다.
- 비인증·승인 대기·비활성·일반 사용자·다른 리더 범위의 접근 차단을 확인한다. 자동 예시 시드는 실행하지 않는다.
- 웹/앱·CSV·서비스 토큰을 포함한 팀 시연 흐름은 예시 데이터 리허설에서 검증한다. 실업무 자료를 임의 완료/취소하며 시험하지 않는다.

통과한 실제 이전에서만 프록시 업스트림을 대상 장비로 전환한다. **원본 Spring이 멈춘 것을 확인하고 대상 한 곳만** 승인된 알림·공휴일 갱신을 활성화한다. 환경 파일 수정만으로 컨테이너 설정이 바뀌지는 않는다. `stop spring` → 마지막 로그 수집 → 같은 배열의 `up -d --no-deps --wait spring` 순서로 재생성한다. 리허설에서는 예약 작업을 활성화하지 않는다.

새 장비 경로에 맞춰 일일 백업·장비 밖 복사, 로그 수집, 디스크 Slack 경고를 등록/검사한다. 이전 장비의 예약 작업이 동시에 돌지 않게 확인한다. 서비스 로그는 백업에 없으므로 기존 장비의 보관 기록도 유지한다.

## 7. 실패·복귀·인계 기록

실패하면 대상 쓰기/예약 작업을 계속 막고 원본을 보존한다. 대상의 신규 업무 데이터가 없고 원본 내용/스키마가 유지된 경우 원본 재가동·프록시 복귀를 수행할 수 있다. 대상에서 새 기록이 생겼으면 먼저 보존·대조·재처리 범위를 합의한다. 복귀하며 새 완료 기록을 잃어버리지 않는다.

| 인계 기록 | 현재 범위 / 실제 수행 후 작성 |
| --- | --- |
| 실행자·날짜·두 커밋·장비/이미지 | 실제 운영 Mac 이전 미실행 |
| 백업 파일·해시·장비 밖 복사 확인 | 실제 운영 대상에서 확인 필요 |
| 준비·복원·검증·중단 시간 | 빈 장비 전체 시간 미측정 |
| DB·SQLite·PDF 비교 | 11/23 같은 Windows PC의 격리 복원 기록은 [백업 안내](BACKUP_RESTORE_GUIDE.md) 참조 |
| 외부 접속·권한·웹/앱·검색·예약 | 실제 운영 대상에서 확인 필요 |
| 전환/복귀 결과·남은 이슈 | 실제 수행 후 작성 |

문서 명령 확인과 기존 로컬 복구 기록을 **빈 Mac에서 수행한 시간 포함 리허설 증적과 구분**한다. 확인하지 않은 항목을 완료로 표시하지 않는다.
