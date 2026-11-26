# Spring 통합 운영 Compose

Spring·Nginx 프론트·NLP·PostgreSQL을 한 프로젝트에서 실행하는 구성이다. 루트 `compose.yaml`도 이 파일을 include하여 같은 프로젝트로 실행한다. 기존 `compose.spring-*` 개발 환경과 `compose.fastapi.yaml`의 FastAPI 구성은 별도 프로젝트로 유지한다. 이 문서의 명령은 저장소 루트에서 실행한다.

## 구성과 데이터

- 실행 파일: `infra/compose.production.yaml`
- 네트워크: `infra/compose.production.networks.yaml`을 Compose `include`로 읽는다. Docker Compose 2.24.4 이상을 사용한다. [Docker include 문서](https://docs.docker.com/reference/compose-file/include/)
- 프록시: `infra/nginx/portal.conf.template`, 프론트 이미지에 반영한다.
- 운영 TLS 프록시 뒤의 HTTPS 연결은 [Mac·HTTPS 안내](MAC_HTTPS_GUIDE.md)에 따라 `infra/compose.production.https.yaml`을 추가한다.
- 장비 폴더: `${PORTAL_DATA_DIR}/postgres`에 PostgreSQL, `${PORTAL_DATA_DIR}/nlp/state`에 SQLite와 업로드 PDF, 같은 `nlp` 아래에 모델·벡터 캐시를 둔다. 데이터에 named volume을 사용하지 않는다.
- 포트: 프론트의 `127.0.0.1:${PORTAL_HTTP_PORT}`만 호스트에 바인딩한다. DB·Spring·NLP 포트는 Docker 네트워크에서만 사용한다.
- 네 서비스 모두 `restart: unless-stopped`, 헬스체크, 설정 가능한 메모리 상한을 사용한다. Docker/Colima 자체의 장비 부팅 시 기동은 운영 장비에서 별도 설정·검증한다. 수동으로 정지한 컨테이너의 재시작은 이 정책이 보장하지 않는다. [Docker 재시작 정책 문서](https://docs.docker.com/engine/containers/start-containers-automatically/)
- 이미 생성된 포털의 로그인 후 복구를 위한 [Mac 시작 에이전트](MAC_STARTUP_GUIDE.md)를 준비했다. 이것은 수동 정지한 기존 컨테이너도 시작하므로 유지보수 전에 해제한다. Colima 기동과 실제 Mac 전체 재부팅 복구의 완료 증거는 아니다.
- 로컬 로그는 파일당 10MB·3개로 크기를 제한한다. 최소 14일 보관은 [호스트 로그 수집기](LOG_RETENTION_GUIDE.md)를 별도로 실행하며, Docker 크기 제한만으로 충족됐다고 보지 않는다.

기존 `ax-portal-spring-proxy_spring-db-data` 볼륨의 자료가 새 호스트 폴더로 자동 이동하지 않는다. 기존 업무 데이터를 사용할 때는 먼저 백업하고, 별도의 빈 폴더에 복원한 뒤 전환한다. 현재 실행 중인 개발 DB나 NLP 폴더를 검증 프로젝트에 동시에 연결하지 않는다.

장비를 옮길 때는 [통합 이전 절차](MIGRATION_GUIDE.md), 같은 장비에서 승인된 버전을 적용할 때는 [데이터 보존 업데이트 절차](UPGRADE_GUIDE.md)를 따른다. 백업 성공과 실제 운영 전환/복구 검증은 구분한다.

## 최초 준비

Apple Silicon Mac에서는 운영 측이 준비한 Colima와 Docker CLI·Compose를 사용할 수 있다. Windows Docker Desktop에서의 검증과 실제 Mac·Linux 호스트 검증은 구분한다.

macOS/Linux:

```sh
cp infra/production.env.example .env.production
mkdir -p local-data/production/postgres local-data/production/nlp
id -u
id -g
```

Windows PowerShell:

```powershell
Copy-Item infra/production.env.example .env.production
New-Item -ItemType Directory -Force local-data/production/postgres, local-data/production/nlp
```

`.env.production`에 DB 비밀번호와 서버 간 토큰을 난수로 입력하고, 시험용 로그인 사용 시 공통 비밀번호도 설정한다. 실제 값은 Git에 넣지 않는다. 위 `Copy-Item`/`cp`는 환경 파일이 없는 최초 준비 때만 실행한다.

`PORTAL_DATA_DIR`의 상대 경로는 **Compose 파일이 있는 `infra/` 기준**이다. 예시 `../local-data/production`은 저장소 루트의 `local-data/production`을 뜻한다. 실제 운영에서는 장비의 절대 경로로 지정해도 된다. Windows 경로는 `C:/portal-data`처럼 `/`로 쓸 수 있다. 경로를 바꾸면 그 아래 `postgres`·`nlp` 폴더를 먼저 만든다. 폴더 누락 시 자동 생성하지 않고 시작을 거절한다. macOS/Linux에서는 `LOCAL_UID`·`LOCAL_GID`를 NLP 폴더 소유자의 `id -u`·`id -g`와 맞추고 Colima가 해당 경로를 공유하는지 확인한다.

기존 개발 프록시가 3080을 쓰고 있으면 다른 포트(예: `PORTAL_HTTP_PORT=3083`)와 별도 데이터 폴더를 사용한다.

## 실행·정지

설정 검사에는 비밀값을 출력하지 않는 `--quiet`를 사용한다.

아래 명령은 기존 운영 절차와 HTTPS·백업 도구의 파일 선택을 유지한다. 기본 루트 실행은 `.env`를 읽으며, `.env.production`은 자동 선택하지 않는다. 이미 `.env.production`을 준비했다면 `docker compose --env-file .env.production up -d --build --wait --wait-timeout 650`으로도 같은 구성이 실행된다. 최초 `.env` 준비 후 기본 실행은 루트 [README](../README.md)를 따른다. include는 각 파일의 상대 경로를 유지하므로 루트 진입점에서도 `PORTAL_DATA_DIR`는 `infra/` 기준이다.

HTTPS override는 아래 운영 파일에 병합한다. 루트의 include 위에 `-f infra/compose.production.https.yaml`을 직접 추가하는 방식은 사용하지 않는다.

```sh
docker compose --env-file .env.production -f infra/compose.production.yaml config --quiet
docker compose --env-file .env.production -f infra/compose.production.yaml up -d --build --wait --wait-timeout 650
docker compose --env-file .env.production -f infra/compose.production.yaml ps
```

기본 접속은 `http://127.0.0.1:3080/portal/login`이다. 모델이 필요한 첫 작업은 다운로드·로딩 시간이 들 수 있다. 이미 보관된 모델 캐시는 `PORTAL_DATA_DIR/nlp`에서 재사용한다.

```sh
docker compose --env-file .env.production -f infra/compose.production.yaml down
```

정지·재생성 후에도 장비 폴더는 유지된다. 데이터 폴더 삭제나 기존 폴더 초기화는 정지 절차에 포함하지 않는다. 다른 프로젝트 이름을 쓰려면 모든 명령에 같은 `-p <프로젝트명>`을 적용한다. 기존 폴더의 PostgreSQL 비밀번호는 환경 파일만 바꿔도 변경되지 않는다.

## 빈 초기화와 예시 데이터

새 PostgreSQL은 Flyway로 스키마만 생성하며, 업무 예시는 자동 입력하지 않는다. NLP는 읽기 전용 `infra/production-nlp-seed`의 빈 카탈로그로 시작한다. 기존 SQLite가 있으면 그 자료를 유지한다. 이 빈 카탈로그에는 업무 예시·PDF가 없고 관리자가 등록한 자료부터 사용한다.

시험용 계정·업무 예시가 필요한 **별도 검증 환경에서만** 다음 명령을 명시적으로 실행한다.

```sh
docker compose --env-file .env.production -f infra/compose.production.yaml run --rm --no-deps spring --seed
```

운영 관리자 최초 권한 부여와 제공 인증 연계는 백엔드·운영 측의 절차를 따른다. 현재 Spring은 운영 답변에 따라 `AUTH_MODE=test` 로그인만 구현돼 있다. `AUTH_MODE=google`로 바꾼다고 Google 로그인이 구현되는 것은 아니다. 시험용 로그인 비밀번호가 없으면 로그인을 거절한다.

## 환경변수

`infra/production.env.example`을 기준으로 관리한다. Compose 환경 파일은 서비스에 통째로 전달하지 않고 아래 항목을 명시적으로 연결한다.

| 변수 | 용도 | 기본값 | 필수 여부 |
| --- | --- | --- | --- |
| PORTAL_DATA_DIR | postgres·nlp를 담는 장비 폴더 | 예시 `../local-data/production` | 필수, 하위 폴더 사전 생성 |
| PORTAL_HTTP_PORT | 프론트 루프백 접속 포트 | `3080` | 선택 |
| BASE_PATH | 프론트·Spring·프록시의 하위 경로 | `/portal` | 선택, 변경 시 프론트 재빌드 |
| DB_NAME | 업무 DB 이름 | `portal_spring` | 선택 |
| DB_USER | DB 연결 사용자 | `portal_spring` | 선택 |
| DB_PASSWORD | DB 비밀번호 | 없음 | 필수 |
| NLP_SERVICE_TOKEN | Spring·NLP 공통 서버 간 토큰 | 없음 | 필수 |
| AUTH_MODE | Spring 인증 방식 | `test` | 선택, 현재 구현 범위 확인 |
| TEST_LOGIN_PASSWORD | 시험용 로그인 비밀번호 | 없음 | 시험용 로그인 시 필수 |
| SESSION_TIMEOUT | 미사용 세션 만료 | `4h` | 선택 |
| SESSION_MAX_AGE | 로그인 최대 유지 | `12h` | 선택 |
| SESSION_COOKIE_SECURE | HTTPS 전용 세션 쿠키 | `false` | HTTPS 운영 시 `true` |
| NLP_TIMEOUT | Spring의 NLP 응답 대기 | `30s` | 선택 |
| DB_MEMORY_LIMIT | DB 메모리 상한 | `1g` | 선택 |
| SPRING_MEMORY_LIMIT | Spring 메모리 상한 | `1g` | 선택 |
| NLP_MEMORY_LIMIT | NLP 메모리 상한 | `3g` | 선택 |
| FRONTEND_MEMORY_LIMIT | Nginx 메모리 상한 | `256m` | 선택 |
| JAVA_TOOL_OPTIONS | Spring JVM 설정 | `-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError` | 선택 |
| LOCAL_UID, LOCAL_GID | NLP 실행 사용자·그룹 | 각각 `1000` | macOS/Linux 폴더 소유자에 맞춤 |
| ALERT_CHANNEL | 업무 메신저 채널 | `DISCORD` | 선택, 운영 채널 확인 |
| ALERT_WEBHOOK_URL | 업무 알림 Webhook | 없음 | 실제 알림 시 필요 |
| ALERT_SCHEDULER_ENABLED | 업무 알림 예약 실행 | `true` | 선택, 동일 채널은 한 서버만 실행 |
| ALERT_DUE_SOON_DAILY | 임박 알림의 매 영업일 발송 | `true` | 선택 |
| HOLIDAY_API_KEY | 특일 정보 API 키 | 없음 | 자동·수동 API 갱신 시 필요 |
| HOLIDAY_SYNC_ENABLED | 공휴일 자동 갱신 | `true` | 선택, 키가 없으면 실행 안 함 |

메모리 기본 상한 합계는 5.25GiB이며 실제 사용량을 뜻하지 않는다. 운영 Mac에서는 런타임·OS·다른 서비스의 여유를 포함해 측정 후 조정한다. 이 파일에 CPU 아키텍처를 고정하지 않았으며 Apple Silicon에서의 이미지 빌드·실행은 실기기로 확인해야 한다.

## 운영 측 인계 설정 — M1 iMac·메모리 8GB

운영 측 안내에 따라 백업은 운영 Mac에 동기화된 Google Drive 폴더에 저장하고, 개발 단계에서는 일반 로컬 폴더로 시험할 수 있다. 포털과 CI 러너가 같은 8GB 장비를 사용하므로 아래 값은 **적용 후 실측할 시작 권장값**이다. 실제 Mac에서 여유 있게 실행된다는 성능 보증이나 운영 적용 완료 기록은 아니다.

| 설정 위치 | 설정 | 시작 권장값·적용 범위 |
| --- | --- | --- |
| `.env.production` | `DB_MEMORY_LIMIT` | `1g` |
| `.env.production` | `SPRING_MEMORY_LIMIT` | `1g` |
| `.env.production` | `NLP_MEMORY_LIMIT` | `3g` |
| `.env.production` | `FRONTEND_MEMORY_LIMIT` | `256m` |
| `.env.production` | `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError` |
| 백업 실행 호스트 셸·예약 작업 | `BACKUP_DIR` | 운영: Drive 동기화 폴더 안의 백업 전용 하위 폴더 절대 경로. 시험: 별도 로컬 폴더 |
| 같은 백업 실행 환경 | `BACKUP_RETENTION_DAYS` | `14`. 새 백업 성공 후 이 도구의 기한 지난 백업만 정리 |
| 같은 백업 실행 환경 | `BACKUP_GPG_RECIPIENT` | 현행 암호화 도구가 사용할 공개키 전체 지문. 시험에는 시험용 키 사용 가능 |
| Mac 디스크 에이전트 생성 옵션 | `--path` | 실제 `PORTAL_DATA_DIR`와 같은 호스트 경로. 기본 `local-data`와 다른 디스크면 반드시 지정 |
| 같은 생성 옵션 | `--threshold` | `80`(%). 사용률이 기준 이상이면 경고 |
| 같은 생성 옵션 | `--cooldown-hours` | `6`. 같은 경로의 전송 성공 후 반복 경고 억제 시간 |

네 서비스의 상한 합계 5.25GiB에는 CI 작업·Docker/Colima VM·macOS 메모리가 포함되지 않는다. 남는 명목상 2.75GiB가 충분하다고 가정하지 않는다. Colima에 장비의 8GB 전체를 배정하지 말고, 포털 단독 실행과 CI 동시 실행을 구분해 측정한다. 운영 측은 무거운 빌드·테스트의 동시 실행을 줄이고 메모리 압력/OOM이 생기면 CI 부하와 서비스 상한을 함께 조정한다. Java 힙 외 메모리도 Spring 상한에 포함된다.

메모리 변경 후 위 실행 명령으로 구성을 다시 적용한다. `docker stats --no-stream`, Mac 메모리 압력·스왑, Colima 사용량을 함께 본다. 최초 NLP 모델 로딩과 실제 문서 처리 중 정상 응답·컨테이너의 `OOMKilled` 여부도 확인한다. VM 메모리/디스크 크기와 CI 러너 상한은 이 Compose 파일의 관리 범위 밖이다.

### 백업 경로 적용

저장소 루트 Bash에서 기존 백업 시험 환경에 준비된 시험용 키로 실행하는 예시다. 운영에서는 목적지를 운영 측의 동기화 폴더로 바꾸고 복구 키 관리도 확인한다.

```sh
export BACKUP_DIR="$PWD/local-data/operator-backup-test"
export BACKUP_RETENTION_DAYS=14
export BACKUP_GPG_RECIPIENT='<준비된 공개키의 전체 지문>'
bash infra/scripts/backup-spring-portal.sh \
  --env-file .env.production -f infra/compose.production.yaml
```

`BACKUP_*`는 **호스트 스크립트의 환경변수**다. `.env.production`에 적는 것만으로 백업 셸이나 예약 작업에 전달되지 않는다. [Mac 일일 예약 설정](MAC_BACKUP_GUIDE.md)은 목적지·공개키 지문·도구 경로·context·Compose 옵션을 명시해 실행기에 전달한다. 매일 09:30은 팀의 기존 선택이며 운영 Mac의 시간대·실행 계정을 확인해 별도로 등록한다. Windows 예약을 Mac 등록 완료로 보지 않는다.

Drive에는 생성된 백업 파일을 저장한다. 실행 중인 PostgreSQL/NLP 원본 폴더를 직접 동기화하는 방식으로 바꾸지 않는다. 로컬 파일 생성과 Drive 동기화 완료를 구분하며, 운영 측 적용 후 동기화 완료·장비 밖에서의 접근·복구를 확인한다. [백업·복구 절차와 기존 로컬 검증 결과](BACKUP_RESTORE_GUIDE.md)를 따른다. 명세 필수 범위는 DB·파일의 일일 백업, 장비 밖 복사와 복구 절차이며 GPG는 현행 구현의 암호화 방식이다.

### 디스크 경고 기준 적용

Python 3.10 이상이 설치된 **대상 Mac**에서 실제 운영 데이터의 호스트 경로로 바꿔 생성한다.

```sh
python3 infra/scripts/build-macos-disk-agent.py \
  --path '/실제/운영 데이터 폴더' --threshold 80 --cooldown-hours 6
```

미전송 모드의 plist만 만들며 설치하지 않는다. 시작 시 1회·매시간 검사한다. 실제 Slack 전송은 `--send-slack`을 명시해 생성하고 대상 Mac에 비밀 URL을 별도로 준비해야 한다. [Mac 자동 검사 설정](README.md#mac-자동-검사-설정-준비-실기기-설치-전)의 설치·권한 안내를 따른다. 경로·기준값 변경 시 기존 plist를 검토·보관한 뒤 다시 생성하고 설치된 에이전트도 다시 등록한다. 기존 파일은 자동 덮어쓰지 않는다.

검사는 지정한 호스트 폴더가 속한 파일시스템을 측정한다. Colima VM 내부 디스크/이미지·빌드 캐시의 잔여 공간과 Drive 계정 저장 용량을 대신 검사하지 않는다. CI 캐시는 운영 측이 별도로 관찰하며 데이터 폴더를 자동 삭제하지 않는다.

설정 연결·옵션 전달·실패 경계는 로컬/오프라인 검사로 확인할 수 있다. 실제 M1/ARM64 실행, CI 동시 부하, Mac 부팅 후 복구·일일 예약·Drive 동기화·디스크 알림 수신은 운영 측 적용 후 확인한다. 로컬 시험 허용을 운영 검증의 완료나 면제로 표시하지 않는다.

2026-11-25 인계 설정 검증: Windows에서 Compose 설정 검사 10개와 백업 경로/실패 처리 검사 6개, 네트워크를 차단한 Linux 컨테이너에서 Unix 디스크 검사 11개가 통과했다. 사용자 지정 경로(공백·한글 포함)·경고 75%·중복 억제 12시간이 plist부터 검사기 호출까지 전달됐고, 범위 밖 설정은 실행 전에 거절됐다. 백업 검사의 GPG/Docker는 대역이며 새 실제 백업·Drive 복사나 Mac 설치를 수행한 결과는 아니다. 기존 실제 백업·복구 기록은 별도 가이드를 따른다.

## 로컬 검증 결과 — 2026-11-20

Windows Docker Desktop의 Linux 컨테이너에서 기존 개발 프로젝트와 분리한 `ax-portal-production-check` 프로젝트로 검증했다. 접속 경로는 기본값 대신 `/itlab/portal`, 호스트 포트는 `54587`, 데이터는 별도의 빈 `local-data/production-compose-check-20261120/data` 폴더를 사용했다. 실제 비밀번호·토큰과 검증 자료는 Git에서 제외했다.

| 확인 항목 | 결과 |
| --- | --- |
| 이미지 빌드·최초 기동 | 네 서비스 모두 빌드·healthy, Flyway V1~V7 적용 |
| 빈 저장소 | 계정·과정·할 일 0건, NLP 문서·QA·의도·예문 0건, 자동 예시 입력 없음 |
| 명시적 검증 시드 | 별도 `--seed` 실행 후 계정 21·과정 20·할 일 480건, NLP는 빈 상태 유지 |
| 접속·자원 | 변경한 하위 경로의 화면·정적 파일 정상, 프론트만 루프백 포트 공개, 메모리 상한·호스트 bind mount 실적용 |
| 첫 관리자 자료 | 빈 NLP에 첫 공통 PDF 업로드 202 → 추출 완료, 프록시를 통한 목록·본문·PDF 200 및 Range 206 확인 |
| 접근 권한 | 비로그인·로그아웃 후 PDF 401, 일반 사용자의 관리자 API 및 알 수 없는 사업 403 |
| 프로세스 종료 후 자동 복구 | 네 서비스의 주 프로세스를 순차 종료한 뒤 자동 재시작·healthy 확인, DB 세션으로 로그인 유지 및 PDF 재조회 성공 |
| 컨테이너 전체 재생성 | 같은 호스트 폴더로 다시 기동해 DB 건수·NLP 내용·PDF SHA-256 유지, 로그인 후 재조회 성공 |
| 기존 개발 환경 | 기존 DB 건수와 NLP 내용·질의 기록·원본 PDF 5개의 해시 유지 |

운영 Compose 설정 검사 4개와 NLP 전체 오프라인 테스트 210개가 통과했다. 설정 검사는 CI에도 연결했다. 빈 NLP에서 첫 공통 자료 등록을 막던 가상의 `공통` 사업 기본값을 보완하고, 기존 사업 간 권한 차단도 회귀 테스트로 확인했다.

문서 추출 검증에서는 기존의 공개 모델 캐시만 재사용했다. 이 검증은 완전히 새 장비에서의 다운로드·전체 복구 시간 측정이나 실제 Mac 성능 검증을 대신하지 않는다.

## 루트 Compose 실제 기동 재검증 — 2026-11-25

dev `bcb8374`(루트 Spring 진입점 변경 #145)를 Windows Docker Desktop/Linux x86_64에서 실제 빌드·기동했다. 기존 환경과 분리한 `ax-portal-root-check-20261125` 프로젝트, 새 DB/NLP 호스트 폴더와 난수 비밀값, 루프백 임시 포트 `50195`를 사용했다. 실제 `.env`·`.env.production`은 변경하지 않았고 검증 프로젝트의 외부 알림·공휴일 자동 작업은 껐다.

다음은 이번에 실행한 명령이다. `-f` 없이 저장소 루트 `compose.yaml`의 기본 파일 선택을 사용한다. 환경 파일과 데이터 폴더는 검증용으로 별도 준비한 것이며 Git에 포함하지 않는다. 일반 운영의 최초 준비와 기본 포트는 위 안내를 따른다.

```sh
docker compose --env-file local-data/root-runtime-check-20261125/check.env \
  -p ax-portal-root-check-20261125 up -d --build --wait --wait-timeout 650
```

| 확인 항목 | 결과 |
| --- | --- |
| 기본 실행 대상·실제 기동 | FastAPI `portal` 없이 `db`, `spring`, `nlp`, `frontend` 모두 빌드·healthy |
| 빈 저장소 | Flyway V1~V7 성공, 계정·과정·할 일·처리 기록 0건, NLP 문서·QA·의도·예문 0건. 자동 예시 입력 없음 |
| 포트·데이터·자원 | 프론트만 루프백 공개, DB/Spring/NLP 호스트 포트 없음. 검증 전용 bind 폴더·메모리 상한·자동 재시작 정책 실적용 |
| 명시적 검증 시드 | 새 빈 DB에만 `run --rm --no-deps spring --seed`를 실행해 계정 21·과정 20·할 일 480·처리 기록 119건 생성 |
| 로그인·업무 조회 | 시험 로그인 200, 내 할 일 34건·과정 3건, 할 일 상세·담당자 홈 200. 브라우저 로그인과 할 일 목록의 실제 34개 행 표시 확인 |
| 문서 흐름 | 검증 PDF 업로드 202 → 추출 완료, 목록·원본 파일·쪽별 추출 원문 200. 원본 SHA-256 일치, `Range: bytes=0-4`에 206 및 `%PDF-` 확인 |
| 접근 차단·로그아웃 | 비로그인 API/문서 401, 일반 사용자의 관리자 API 403, 인증된 요청의 CSRF 누락 403, 정상 로그아웃 204 및 이후 API/문서 401 |
| 네 컨테이너 전체 재생성 | 같은 명령에 `up -d --force-recreate --no-build --wait --wait-timeout 650`을 사용. 네 컨테이너 ID가 모두 변경되고 같은 bind 폴더·DB 건수·NLP 내용·PDF 해시 유지. 기존 JDBC 로그인 세션 및 업무/문서 재조회 성공 |
| 종료·증거 | 검증 종료 후 새 프로젝트의 컨테이너만 `stop`. 데이터와 JSON 결과·이미지 ID·화면 캡처는 Git 제외 `local-data/root-runtime-check-20261125/`에 보존. 다른 프로젝트에 정지·재생성·시드 명령을 실행하지 않음 |

초기 내장 브라우저에서는 문서 목록·상세 경로와 로그인 세션을 확인했지만 iframe PDF 본문은 확인하지 못했다. 이후 아래 일반 Windows Chrome 검증으로 PDF 본문 표시를 추가 확인했다.

### 일반 Windows Chrome PDF 확인 — 2026-11-25

같은 검증 프로젝트를 기존 이미지·데이터로 다시 기동하고 **Google Chrome 157.0.8103.79**에서 확인했다. 실행 이미지의 코드 기준은 계속 `bcb8374`다. 기록 작성 시 dev에 반영된 `0340f3d`(#147 반응형 변경)를 새로 빌드한 결과는 아니다.

- 시험용 담당자로 로그인 → 사업 1 선택 → 문서 목록의 검증 PDF 제목을 눌러 상세 화면에 진입했다. Chrome의 비밀번호 저장 안내는 저장하지 않고 닫았다.
- 포털 iframe 안에서 **「사내 생활 안내서 (예시)」의 한글 본문·페이지 미리보기·1/6 페이지 표시·「PDF 로드 완료」**를 확인했다. 파일 다운로드 성공만으로 화면 표시를 판정한 것이 아니다.
- 같은 환경에서 로그인·내 할 일 34건·과정 3건·PDF 200·Range 206·원본 해시·일반 사용자 관리자 접근 403·CSRF 누락 403·로그아웃 후 401도 다시 확인했다.
- 결과 JSON과 화면 캡처는 Git 제외 `local-data/root-runtime-check-20261125/windows-chrome-pdf.*`에 보관한다. 실제 비밀번호·서버 토큰과 화면 캡처는 PR에 포함하지 않는다.

**Mac 장비에 접근할 수 없어 Mac/ARM64·Colima·launchd·운영 HTTPS는 미검증으로 보류한다.** 이 제약은 필수 요건이 면제됐다는 뜻이 아니며, Windows Chrome 결과를 Mac 실측으로 대체 판정하지 않는다. 장비 제공 또는 대체 검증 인정 여부는 운영 측 확인 대상이다.

공개 모델 캐시만 새 검증 폴더에 복사해 재사용했다. 이 결과는 루트 HTTP 구성의 로컬 실측이며 실제 Mac/ARM64, 운영 HTTPS 인증서, 빈 장비 전체 복구 시간, 장비 밖 백업 검증을 대신하지 않는다.

## 다음 운영 검증

- HTTPS 전용 override와 로컬 TLS 점검은 [Mac·HTTPS 안내](MAC_HTTPS_GUIDE.md)를 따른다. 실제 사내 도메인·인증서·운영 프록시 연결은 현장에서 검증한다.
- 운영 Mac의 부팅 후 Colima·서비스 자동 복구, 성능·메모리·폴더 권한.
- 운영 구성의 백업 대상 선택과 별도 빈 폴더 복원은 [운영 백업·복구 안내](BACKUP_RESTORE_GUIDE.md)를 따른다. 일일 실행·장비 밖 복사·전체 빈 장비 복구 시간은 운영 장비에서 추가 검증한다.
- 전체 로그 14일 보관은 [로그 보관 안내](LOG_RETENTION_GUIDE.md)의 호스트 수집기를 별도로 실행한다. Compose의 `local` 로그 회전만으로 14일을 보장하지 않는다. 실제 Mac 자동 실행·운영 기간 증적과 Slack 디스크 경고는 현장에서 검증한다.

이번 구성 정리로 위 항목까지 완료됐다고 판단하지 않는다.
