# 실행·배포·백업 설정

- [운영 배포와 검증 인계](OPERATOR_HANDOFF.md): 운영 측 입력값, 적용 순서, 가이드 연결과 남은 검증 결과 기록표.
- [Spring 통합 운영 Compose](PRODUCTION_GUIDE.md): 호스트 데이터 폴더, 전체 서비스 재기동·메모리·네트워크·환경변수와 한 명령 실행.
- [운영 Mac·HTTPS 연결](MAC_HTTPS_GUIDE.md): TLS 프록시 연결용 override와 Secure 쿠키·전달 헤더 점검.
- [운영 Compose 암호화 백업·복구](BACKUP_RESTORE_GUIDE.md): 백업 대상 선택과 별도 빈 환경 복원 절차.
- [전체 서비스 로그 14일 보관](LOG_RETENTION_GUIDE.md): 호스트 로그 수집·조회·보관 정리와 Mac 자동 실행 등록 절차. 실제 Mac 설치는 별도 확인.
- [Spring·NLP 의존성 취약점 검사](DEPENDENCY_AUDIT_GUIDE.md): 운영 의존성 해석, OSV 검사, 실패 판정과 수동 실행.
- [통합 서비스 보안 점검 결과](SECURITY_REVIEW.md): 2026-11-25 Spring·NLP·운영 구성의 코드/테스트 점검과 남은 운영 Mac 검증.
- [장비 이전 절차서](MIGRATION_GUIDE.md): Spring DB·NLP SQLite/PDF 통합 이전, 검증·접속 전환과 시간 기록. 실제 빈 Mac 리허설은 별도 검증.
- [데이터 보존 업데이트 절차](UPGRADE_GUIDE.md): 통합 백업·구 이미지 보존·마이그레이션·검증·복귀 조건. 실제 운영 업데이트는 미실행.

- 담당자: 이동제
- 기술 스택: Docker Compose, PostgreSQL 16 + pgvector
- 담당 범위: 실행·배포·백업 설정

## 실행 및 사용 방법

기본 루트 Compose는 Spring 통합 운영 구성입니다. 전체 실행은 [루트 안내](../README.md)를 따릅니다. 아래는 기존 호스트 개발용 DB(`local-data/postgres`)만 따로 실행하는 절차이며 FastAPI 구성 파일을 명시합니다.

1. 저장소 최상위에서 `.env.example`을 `.env`로 복사합니다.
2. `.env`의 `DB_PASSWORD`를 로컬 개발용 비밀번호로 바꿉니다. 실제 값은 저장소에 올리지 않습니다.
3. 아래 명령으로 설정을 확인하고 DB를 실행합니다.

```sh
docker compose --env-file .env -f compose.fastapi.yaml config --quiet
docker compose --env-file .env -f compose.fastapi.yaml up -d db
docker compose --env-file .env -f compose.fastapi.yaml ps
```

`db`가 healthy 상태이면 연결 준비가 된 것입니다. 오류는 `docker compose --env-file .env -f compose.fastapi.yaml logs --tail 100 db`로 확인합니다.

DB 파일은 호스트의 `local-data/postgres/`에 저장되며 Git에서 제외됩니다. `docker compose --env-file .env -f compose.fastapi.yaml down`으로 종료해도 이 폴더는 유지됩니다. 이 폴더를 삭제하면 데이터가 사라집니다.

| 환경변수 | 용도 | 예시/기본값 | 필수 여부 |
| --- | --- | --- | --- |
| DB_HOST | 이후 연결할 백엔드의 Compose 내부 DB 호스트 | db | 백엔드 연결 시 필요 |
| DB_PORT | Compose 내부 DB 포트 | 5432 | 백엔드 연결 시 필요 |
| DB_NAME | 최초 생성할 데이터베이스 이름 | portal | 필수 |
| DB_USER | 최초 생성할 DB 사용자 | portal | 필수 |
| DB_PASSWORD | 최초 생성할 DB 비밀번호 | 기본값 없음, 예시를 교체 | 필수 |
| DB_PUBLISHED_PORT | 개발 장비에서 접근하는 포트 | 5432 | 선택 |

컨테이너의 백엔드는 `db:5432`, 호스트의 DB 도구는 `127.0.0.1:5432`로 연결합니다. 호스트 포트가 충돌하면 `DB_PUBLISHED_PORT`만 변경합니다. 현재 호스트 포트는 로컬 개발용이며 운영 프록시 통합 시 재검토합니다.

DB 계정 변수는 빈 데이터 폴더로 처음 실행할 때 적용됩니다. 이미 초기화한 DB는 `.env`만 바꿔도 계정과 비밀번호가 변경되지 않습니다.

pgvector가 포함된 이미지를 사용하지만 `CREATE EXTENSION vector`와 테이블 생성은 백엔드의 Flyway 마이그레이션에서 처리합니다. 벡터 차원도 NLP 담당자와 합의한 뒤 마이그레이션에 반영합니다.

실제 Mac 실행, 장비 부팅 후 자동 기동, 백업·복구는 아직 검증하지 않았습니다.

## Spring 로컬 포털 검증

`infra/compose.spring-local.yaml`은 프론트엔드, Spring, PostgreSQL을 별도 프로젝트로 실행합니다. 프론트엔드는 Vite 개발 서버로 실행하고, 브라우저의 `/portal/api` 요청을 Compose 내부의 Spring에 전달합니다. 저장소 루트에서 `infra/spring-local.env.example`을 `.env.spring-local`로 복사하고 로컬 검증용 비밀번호 두 개를 설정합니다.

| 환경변수 | 용도 | 기본값 | 필수 여부 |
| --- | --- | --- | --- |
| SPRING_LOCAL_DB_PASSWORD | 격리 DB 비밀번호 | 없음 | 필수 |
| SPRING_LOCAL_LOGIN_PASSWORD | 시험용 로그인 공통 비밀번호 | 없음 | 필수 |
| SPRING_LOCAL_PORT | Spring API 직접 확인용 루프백 포트 | 8081 | 선택 |
| SPRING_LOCAL_FRONTEND_PORT | 브라우저 접속용 루프백 포트 | 3000 | 선택 |
| SPRING_LOCAL_MEMORY_LIMIT | Spring 컨테이너 메모리 상한 | `1g` | 선택 |
| JAVA_TOOL_OPTIONS | Spring 컨테이너 JVM 옵션 | `-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError` | 선택 |

Spring 컨테이너는 `restart: unless-stopped`로 실행합니다. 메모리 설정은 8GB 운영 Mac의 시작값입니다. 운영 장비에서 요청을 처리할 때 실제 사용량을 측정해 조정합니다. [Spring 메모리 설정](../docs/SPRING_BACKEND.md#메모리)

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml up -d --build --wait
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml ps
```

새 볼륨에서는 Spring 시작 시 Flyway가 스키마를 적용합니다. 예시 데이터는 아래 명령으로 빈 업무 데이터에 명시적으로 넣습니다.

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml run --rm spring --seed
```

브라우저에서 `http://127.0.0.1:3000/portal/login`을 열고 예시 계정 `user01@example.com`과 `SPRING_LOCAL_LOGIN_PASSWORD`에 설정한 값으로 로그인합니다. Spring API를 직접 확인할 때는 `http://127.0.0.1:8081/portal`을 사용합니다. 세션 없이 `GET /api/me`를 호출하면 401과 CSRF 쿠키를 반환합니다. `POST /api/auth/login`에는 이메일·비밀번호와 CSRF 쿠키 값을 담은 `X-XSRF-TOKEN` 헤더를 전달합니다. 같은 세션으로 `GET /api/tasks/my`를 호출해 목록을 확인할 수 있습니다.

2026-11-12 Windows Docker Desktop 검증에서 새 볼륨에 Flyway V1·V2가 적용됐고, 시드 실행 전 사용자와 할 일은 각각 0건이었습니다. 별도 시드 실행 후 시험용 로그인과 내 할 일 조회가 200을 반환했고, 예시 담당자의 할 일 34건을 확인했습니다. 로그아웃 후 같은 조회는 401을 반환했습니다.

프론트엔드를 추가한 뒤에는 별도 빈 볼륨에서 세 서비스의 헬스체크를 확인했습니다. 시드 실행 후 브라우저에서 로그인하고 새로고침해 세션이 유지되는 것을 확인했습니다. 같은 브라우저 세션에서 프론트엔드의 API 호출로 할 일 34건을 조회했습니다.

종료는 같은 `--env-file`과 `-f` 옵션으로 `docker compose down`을 실행합니다. DB 데이터는 이 프로젝트 전용 볼륨에 남습니다.

## Spring 배포용 프론트와 프록시 로컬 검증

Docker Compose 2.24.4 이상에서 위의 `.env.spring-local`을 사용합니다. 배포용으로 빌드한 프론트는 Nginx가 제공하고, 같은 주소의 API 요청은 Spring에 전달합니다. 로컬 HTTP와 시험용 로그인으로 검증하는 구성입니다.

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml up -d --build --wait
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml run --rm spring --seed
```

`http://127.0.0.1:3080/portal/login`에서 예시 계정 `user01@example.com`으로 로그인합니다. 프록시만 루프백 포트를 열고 Spring과 PostgreSQL은 Docker 네트워크에서 통신합니다. 이 구성은 기존 개발용 Compose와 다른 프로젝트 이름과 DB 볼륨을 사용합니다. 예시 데이터 입력은 빈 업무 DB에서만 실행합니다.

| 환경변수 | 용도 | 기본값 | 필수 여부 |
| --- | --- | --- | --- |
| BASE_PATH | 프론트·Spring·프록시가 공통으로 쓰는 접속 경로 | `/portal` | 선택 |
| SPRING_LOCAL_PROXY_PORT | 브라우저 접속용 루프백 포트 | `3080` | 선택 |

`BASE_PATH`는 `/itlab/portal`처럼 `/`로 시작하고 끝에 `/`가 없는 하위 경로입니다. 값을 바꾸면 프론트 빌드에 경로가 반영되도록 `up`을 `--build`와 함께 다시 실행합니다. 종료할 때는 동일한 `--env-file`과 두 `-f` 옵션으로 `docker compose down`을 실행합니다.

2026-11-12 Windows Docker 검증에서 브라우저 로그인, 새로고침 후 세션 유지, 내 할 일 API 34건 조회, 로그아웃 후 API `401`을 확인했습니다. `/itlab/portal`로 바꾼 구성에서도 정적 파일과 Spring API가 설정한 경로에서 응답했습니다.

## Spring 구성에 NLP 추가하기

저장소 루트의 `.env.spring-local`에 로컬 검증용 `NLP_SERVICE_TOKEN`을 설정합니다. 무작위로 생성한 토큰을 사용합니다. 저장소 루트에 `local-data/spring-nlp` 폴더를 만든 뒤 세 Compose 파일을 함께 지정합니다. macOS/Linux에서 폴더를 만든 계정의 UID·GID가 1000과 다르면 각각 `id -u`, `id -g`의 값으로 `LOCAL_UID`, `LOCAL_GID`를 설정합니다.

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml -f infra/compose.spring-nlp.yaml up -d --build --wait --wait-timeout 650
```

처음에는 NLP 이미지와 임베딩 모델을 내려받는 시간이 걸릴 수 있습니다. 이전 프록시 실행에 NLP를 추가하면 같은 프로젝트 이름과 PostgreSQL 볼륨을 사용합니다. Compose는 Spring에 `AI_SERVER_URL=http://nlp:8765/`를 설정하고 두 서비스에 같은 `NLP_SERVICE_TOKEN`을 전달합니다. 기본 구성에서 호스트에는 Nginx 포트만 열립니다. NLP 네트워크는 초기 모델 다운로드를 위해 외부로 나가는 연결을 허용합니다.

| 환경변수 | 용도 | 기본값 | 필수 여부 |
| --- | --- | --- | --- |
| NLP_SERVICE_TOKEN | NLP 서버 간 인증 토큰 | 없음 | NLP 구성을 띄울 때 필수 |
| LOCAL_UID, LOCAL_GID | NLP 컨테이너가 호스트 폴더에 쓸 때 사용할 사용자·그룹 ID | `1000`, `1000` | 선택 |

`local-data/spring-nlp/state`에는 SQLite 상태 DB와 `uploads` 폴더가 남습니다. 모델과 벡터 캐시도 `local-data/spring-nlp` 안에 보관합니다. 종료할 때는 같은 세 Compose 파일로 `down`을 실행합니다.

2026-11-16 Windows Docker에서 네 서비스의 헬스체크를 통과했습니다. Spring 컨테이너에서 NLP 헬스체크에 접근했고, 토큰 없는 문서 조회는 `401`을 반환했습니다. 테스트용 서비스 토큰과 사용자 문맥으로 NLP의 문서 목록과 예시 PDF를 조회했습니다. NLP 컨테이너 재생성 후 기존 SQLite의 무결성과 예시 PDF 4개의 해시를 확인했습니다.

### IntelliJ에서 Spring을 직접 실행할 때

위에서 준비한 `.env.spring-local`과 데이터 폴더를 사용합니다. 저장소 루트에서 개발용 override를 마지막에 지정하고 `nlp`만 시작합니다. 이 override를 지정하면 Docker가 NLP 포트를 `127.0.0.1:8765`에 바인딩합니다.

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml -f infra/compose.spring-nlp.yaml -f infra/compose.spring-nlp.dev.yaml up -d --build --wait --wait-timeout 650 nlp
```

IntelliJ의 Spring 실행 구성에 다음 환경변수를 추가합니다. 데이터베이스 연결과 시험용 로그인 설정은 [Spring 백엔드 실행 안내](../backend/CLAUDE.md#빌드실행)를 따릅니다.

- `AI_SERVER_URL=http://127.0.0.1:8765/`
- `NLP_SERVICE_TOKEN`에는 `.env.spring-local`과 같은 토큰을 넣습니다.

브라우저에서 `http://127.0.0.1:8765/api/health`를 열어 `ready: true`를 확인할 수 있습니다. 개발이 끝나면 기본 Compose 파일 세 개로 `nlp`를 다시 올려 호스트 포트 바인딩을 제거합니다.

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml -f infra/compose.spring-nlp.yaml up -d --wait --wait-timeout 650 nlp
```

### Spring·NLP 암호화 백업과 복구

기본 실행은 세 Compose 파일로 띄운 Spring·NLP 개발 구성을 대상으로 합니다. 운영용은 [운영 백업·복구 안내](BACKUP_RESTORE_GUIDE.md)에 따라 `--env-file .env.production -f infra/compose.production.yaml`을 백업 명령에 전달합니다. 사용자 지정 `-p`도 동일하게 전달하며 개발·운영의 백업 폴더는 분리합니다. Bash, Docker Compose, GnuPG(`gpg`)가 필요합니다. Windows에서는 Git Bash를 사용합니다. `pg_dump`와 SQLite 온라인 백업으로 각각 스냅샷을 만들고, SQLite에 등록된 PDF를 함께 담습니다. 원본 서비스는 실행 상태를 유지합니다. 두 DB의 스냅샷 시점은 서로 다를 수 있습니다.

| 환경변수 | 용도 | 기본값 | 필수 여부 |
| --- | --- | --- | --- |
| BACKUP_DIR | 암호화 파일 저장 폴더. 운영은 Mac에 동기화된 Google 공유 드라이브 폴더, 로컬 시험은 일반 폴더 | 없음 | 필수 |
| BACKUP_GPG_RECIPIENT | 운영 측에서 확인한 공개키의 전체 지문 | 없음 | 필수 |
| BACKUP_RETENTION_DAYS | 스크립트가 만든 암호화 파일의 보관 일수 | `14` | 선택 |
| SPRING_LOCAL_ENV_FILE | Compose 환경 파일 경로 | `.env.spring-local` | 선택 |

운영 측이 제공한 공개키를 `gpg --import`로 백업 실행 계정의 키 저장소에 넣고 지문을 대조합니다. 복호화 개인키는 운영 측이 Mac 밖에 보관합니다. 아래 값을 환경에 맞게 바꿉니다.

```sh
export BACKUP_DIR="$PWD/local-data/spring-backups"
export BACKUP_GPG_RECIPIENT='<확인한 공개키 지문>'
export BACKUP_RETENTION_DAYS=14
bash infra/scripts/backup-spring-portal.sh
```

동기화 폴더에는 `.tar.gz.gpg` 파일을 게시합니다. 임시 평문은 로컬 임시 폴더에 만들고 종료 시 정리합니다. 백업이 성공하면 같은 폴더에서 이 스크립트가 만든 암호화 파일 중 보관 기간이 지난 파일을 정리합니다. 운영 Mac에서는 백업 실행 계정의 키 저장소와 공유 드라이브 경로를 설정하고 매일 실행하도록 등록합니다.

복원은 신뢰할 수 있는 백업 파일과 복호화 키가 있는 환경에서 진행합니다. 아래 임시 작업 폴더는 복원이 끝날 때까지 보관합니다.

```sh
umask 077
archive='<복원할 암호화 백업의 절대 경로>'
restore_dir=$(mktemp -d)
mkdir "$restore_dir/nlp-state"
gpg --output "$restore_dir/portal.tar.gz" --decrypt "$archive" &&
    tar -xzf "$restore_dir/portal.tar.gz" -C "$restore_dir" postgres.dump nlp-state.tar.gz &&
    tar -xzf "$restore_dir/nlp-state.tar.gz" -C "$restore_dir/nlp-state" &&
    sh infra/scripts/check-db-restore.sh "$restore_dir/postgres.dump"
```

리허설 스크립트는 임시 컨테이너에서 PostgreSQL 복원을 검증합니다. 새 장비가 같은 Spring Compose 구성을 사용한다면 빈 DB 서비스만 먼저 띄우고, Spring이 연결하기 전에 덤프를 적용합니다. 복원 대상 장비의 환경 파일과 Compose 파일을 지정합니다.

```sh
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml -f infra/compose.spring-nlp.yaml up -d --wait db
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml -f infra/compose.spring-proxy.yaml -f infra/compose.spring-nlp.yaml exec -T db sh -c \
    'exec pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --single-transaction --exit-on-error --no-owner --no-acl' < "$restore_dir/postgres.dump"
```

NLP가 꺼진 상태에서 풀어낸 `nlp-state`를 비어 있는 NLP 상태 경로에 배치합니다. 파일 소유권을 새 NLP 실행 계정에 맞추고, 서비스 시작 후 로그인·데이터 조회와 PDF 열람을 확인합니다. 복구를 마치면 임시 폴더의 복호화 파일을 정리합니다. 백업에는 환경변수 파일, 키, 모델 캐시가 포함되지 않으므로 배포 설정과 모델 준비 절차는 별도로 확보합니다.

2026-11-16 Windows Docker 리허설에서 공개키만으로 암호화하고 별도 개인키로 복호화했습니다. 보관 기간을 넘긴 백업만 정리됐습니다. 격리 PostgreSQL에 복구한 사용자 21명·할 일 480건은 원본과 일치했고 SQLite 무결성과 PDF 4개 해시도 확인했습니다. 압축을 푼 뒤 격리 DB 시작·복원·비교에는 5초가 걸렸습니다. 운영 Mac의 공유 드라이브 동기화, 일일 실행, 빈 장비 전체 복구 시간은 운영 장비에서 확인합니다.

## Mac 로그인 후 포털 복구

Mac 로그인 후 기존 컨테이너 기동은 [포털 복구 설정](MAC_STARTUP_GUIDE.md)을 따릅니다. 공유 Colima의 기동 방식은 운영 측과 맞추며 실제 Mac 검증은 별도입니다.

## Mac 일일 통합 백업 예약

운영 Mac의 통합 DB·파일 백업 예약은 [매일 09:30 백업 설정](MAC_BACKUP_GUIDE.md)을 따릅니다. 생성기는 자동 설치하지 않으며 실제 Mac 예약·Drive 동기화 확인은 운영 측 적용 후 수행합니다.

## CI

`.github/workflows/ci.yml`은 `main`·`dev` push와 PR에서 다음 검사를 실행합니다. GitHub Actions에서 수동 실행도 가능합니다. 같은 브랜치나 PR에 새 실행이 시작되면 이전 실행을 취소합니다. 프론트엔드, NLP, 운영 스크립트 검사는 `itlab-fast` 러너를 쓰고, Compose 검사는 Docker를 사용할 수 있는 `itlab` 러너를 씁니다.

- Frontend: Node.js 22에서 잠금 파일 기반 설치, lint, 운영 빌드, `npm audit` 실행. high 이상 취약점 또는 검사 오류가 있으면 실패합니다.
- NLP: Python 3.13에서 데이터 검증, 기존 오프라인 단위 테스트, Python 패키지 빌드. 모델 다운로드와 임베딩 성능 평가는 포함하지 않습니다.
- Compose: 실제 비밀값 없이 `.env.example`로 루트 설정을 검사하고, NLP 평가용 Compose도 검사합니다.

`.github/workflows/spring-backend.yml`은 Spring 소스, Gradle 설정, 시드 파일 또는 워크플로가 바뀔 때 Java 21에서 `test bootJar`를 실행합니다. 공통 업무 규칙 테스트를 포함하며, PostgreSQL이 필요한 테스트는 Testcontainers로 별도 pgvector 컨테이너를 띄웁니다. 이 작업은 Docker를 사용할 수 있는 `itlab` 러너에서 실행합니다.

`.github/workflows/dependency-audit.yml`은 Spring 운영·컴파일·테스트 의존성과 운영 NLP의 임베딩·PDF 포함 전이 의존성을 검사합니다. NLP는 Linux ARM64·x64를 각각 해석합니다. OSV-Scanner 2.7.1 바이너리 SHA-256을 검증하고, 취약점·해석/조회 오류·빈 결과는 실패로 처리합니다. 결과와 목록은 Actions artifact에 14일 보관합니다. 추가 런타임 의존성이나 Docker 실행은 필요하지 않습니다. 자세한 범위·도구 라이선스·수동 실행은 [의존성 검사 안내](DEPENDENCY_AUDIT_GUIDE.md)를 따릅니다.

프론트 단위/E2E 테스트는 후속 작업입니다.

CI가 배포하거나 병합 버튼을 자동으로 잠그지는 않습니다. 무료 비공개 조직 저장소의 보호 규칙 제한에 대한 운영 측 답변대로, 팀원 1명 이상 리뷰와 모든 해당 CI 통과를 확인한 뒤 병합합니다. 실패 PR은 병합하지 않습니다.

## DB 수동 백업

기존 개발 DB가 실행 중인 상태에서 저장소 루트에서 실행합니다. 이 DB 전용 스크립트의 기본 대상은 `.env` + `compose.fastapi.yaml`로 고정되어 있습니다. Spring 운영 백업은 [통합 백업 안내](BACKUP_RESTORE_GUIDE.md)를 따릅니다. macOS/Linux는 터미널, Windows는 Git Bash를 사용합니다.

```sh
sh infra/scripts/backup-db.sh
```

기본 저장 위치는 Git에서 제외된 `local-data/backups/`입니다. UTC 시각과 임의 문자열을 포함한 이름으로 PostgreSQL custom-format `.dump` 파일을 생성합니다. 저장 경로를 직접 지정할 수도 있습니다.

```sh
sh infra/scripts/backup-db.sh /path/to/private-backups
```

스크립트는 실행 위치와 관계없이 저장소 루트를 기준으로 동작합니다. `.env`의 DB 설정은 Compose가 읽으며, 비밀번호를 출력하지 않습니다. 백업 중 DB 내용을 변경하지 않고 `pg_dump`로 일관된 스냅샷을 저장합니다. 실패 시 임시 파일을 정리하고 오류 코드로 종료하며, 아카이브 목록 검증에 성공해야 `.dump` 파일로 확정합니다.

백업에는 DB 내용이 담기므로 공개 폴더나 저장소에 올리지 않습니다. 사용자 지정 경로의 접근 권한은 운영자가 관리합니다. 현재 백업은 단일 DB의 스키마·데이터 대상이며 DB 역할/권한, 업로드 파일, 모델, `.env`는 포함하지 않습니다. 복원 대상 계정과 DB는 별도로 준비해야 합니다.

현재는 수동 로컬 백업 단계입니다. 일일 자동 실행, 장비 밖 저장소 복사, 보관 주기, 업로드 파일 백업 및 빈 운영 장비 전체 복원 리허설은 후속 작업입니다. `pg_restore --list` 성공만으로 복원 검증이 완료된 것은 아닙니다.

### 격리된 DB로 복구 검증

```sh
sh infra/scripts/check-db-restore.sh local-data/backups/<backup-file>.dump
```

네트워크·호스트 포트·호스트 볼륨이 없는 일회용 PostgreSQL 컨테이너에 실제 백업을 복원합니다. 별도의 예시 DB에서는 한글·벡터를 포함한 2행을 백업/복원하고 정렬한 데이터의 해시를 비교합니다. 성공/실패 시 임시 컨테이너를 종료하고 자동 삭제합니다. 현재 서비스 DB는 수정하지 않습니다. Docker 엔진과 이미지가 필요합니다.

2026-11-02 Windows Docker 환경 검증 결과:

- 실제 로컬 백업 복원 성공. 현재 업무 테이블은 0개이므로 업무 데이터 복구 검증은 아직 불가.
- 별도 예시 DB의 한글, 2행, vector(3) 데이터 왕복 비교 성공. vector(3)은 검증 전용이며 서비스 벡터 차원 결정과 무관.
- 임시 DB 시작부터 검증까지 6초. 이미지 다운로드는 측정에 포함되지 않음.
- 백업 실패 후 복원하는 빈 운영 장비 전체 리허설, 계정/설정 이전, 업로드 파일 복원, Mac 검증은 후속 작업.

## PostgreSQL 로그 보관

기존 개발 DB는 PostgreSQL 로그를 `local-data/postgres-logs/`에 저장하고 하루 또는 10MB마다 새 파일로 전환합니다. 정리 스크립트는 기존 `.env` + `compose.fastapi.yaml`만 선택하므로 예전 예약 작업이 새 기본 운영 DB에 적용되지 않습니다. Spring 운영 로그는 [전체 서비스 로그 안내](LOG_RETENTION_GUIDE.md)를 따릅니다. 시간대는 KST입니다. SQL 전체 로깅과 오류 SQL 문장 출력을 끄지만 오류 메시지에도 데이터가 포함될 수 있으므로 로그를 공개하지 않습니다.

```sh
sh infra/scripts/cleanup-db-logs.sh
```

정리 스크립트는 14일(20,160분)을 초과한 PostgreSQL 로그만 삭제하며 현재 기록 중인 파일은 제외합니다. 활성 로그 경로를 확인하지 못하면 삭제하지 않고 실패합니다. 하루 한 번 실행하면 오래된 로그는 다음 정리 시 삭제됩니다. 현재 Windows PC에는 매일 09:35 KST 작업으로 등록하며 로그인 및 Docker/DB 실행이 필요합니다. Mac의 자동 실행 설정은 별도 작업입니다.

Docker 자체의 시작/종료 로그는 local 드라이버로 파일당 10MB, 3개까지 제한합니다. 이 크기 제한은 14일 보관을 보장하지 않습니다. 위 14일 정책은 PostgreSQL 수집 로그 대상이며 백엔드 등 다른 서비스 로그는 연결 시 추가합니다.

## Windows 디스크 사용량 검사

PowerShell에서 실행합니다. 기본 대상은 저장소의 `local-data`가 위치한 볼륨이며, 기본 경고 기준은 사용률 80% 이상입니다. 대상 폴더는 미리 존재해야 합니다.

```powershell
pwsh -NoProfile -File infra/scripts/check-disk-usage.ps1
pwsh -NoProfile -File infra/scripts/check-disk-usage.ps1 -Path 'C:\' -ThresholdPercent 90
```

실제 볼륨의 용량과 남은 공간을 읽고 상태, 사용률, 남은 GiB, 기준값을 JSON으로 출력합니다. 반올림 전 사용률로 경고를 판정합니다. 종료 코드는 정상 0, 조회 오류 1, 기준 초과 경고 2입니다. 데이터나 디스크 설정을 변경하지 않습니다.

Windows 검사와 Slack 알림은 아래 스크립트로 실행합니다. 예약 실행은 아래 등록 스크립트를 사용하며 Mac용 검사는 후속 작업입니다. Docker 가상 디스크 내부 용량은 호스트 볼륨과 별도이므로 추후 추가 점검이 필요합니다.

### Slack 디스크 경고

PowerShell 7에서 실행합니다. 기본은 미전송 모드이며 경고 메시지만 출력합니다.

```powershell
pwsh -NoProfile -File infra/scripts/notify-disk-usage.ps1
# 전송 없이 경고 분기 시험
pwsh -NoProfile -File infra/scripts/notify-disk-usage.ps1 -ThresholdPercent 1
# 실제 연결 후 명시적으로 전송 활성화
pwsh -NoProfile -File infra/scripts/notify-disk-usage.ps1 -SendSlack
```

실제 전송은 프로세스 환경변수 `DISK_ALERT_SLACK_WEBHOOK_URL`에 Slack Incoming Webhook을 별도로 설정해야 합니다. 이 스크립트는 `.env`를 자동으로 읽지 않습니다. URL을 채팅·커밋·명령행 인자에 넣지 않습니다. Webhook 발급 시 지정한 채널로 드라이브 문자, 사용률, 기준값, 남은 용량만 전송하며 사용자 폴더 경로나 비밀번호는 보내지 않습니다.

같은 검사 경로는 전송 성공 후 기본 6시간 동안 다시 보내지 않습니다(`-CooldownHours`로 변경). 기록은 Git에서 제외된 `local-data/disk-alerts`에 저장하고 동시 실행은 잠금 파일로 제한합니다. 전송 실패 시 성공 시각을 갱신하지 않습니다. 응답 유실 또는 전송 후 상태 기록 실패 시 다음 실행에 중복이 생길 수 있어 정확히 한 번 전송을 보장하지는 않습니다.

종료 코드는 정상 0, 오류 1, 경고 2입니다. 경고 억제·미전송 모드도 2입니다.

2026-11-03 검증 결과: 테스트 기준을 1%로 낮춰 Slack 채널 수신을 확인했습니다. 같은 검사 경로를 재실행했을 때 `SUPPRESSED`가 출력되고 6시간 내 추가 전송이 억제되는 것을 확인했습니다. 기본 기준은 80%이며 테스트 때문에 변경하지 않았습니다. Webhook과 전송 상태 파일은 커밋에 포함하지 않습니다.

### Windows 시간별 자동 검사

사용자 환경변수에 Webhook을 저장한 뒤 PowerShell 7에서 한 번 등록합니다.

```powershell
pwsh -NoProfile -File infra/scripts/register-disk-alert-task.ps1
```

`AX-Portal-Team2-Disk-Alert` 작업을 1분 후부터 매시간 실행합니다. 사용률 80% 이상이면 지정된 Slack 채널로 전송하고 같은 경로는 6시간 중복 제한을 적용합니다. 현재 사용자 로그인 중 실행되며 PC가 꺼져 있으면 실행되지 않습니다. 놓친 실행은 실행 가능한 시점에 처리하도록 설정합니다. 스크립트는 등록된 저장소 경로에 계속 있어야 합니다.

`run-disk-alert.ps1`은 매 실행마다 사용자 환경변수에서 URL을 다시 읽습니다. 실행 기록은 Git에서 제외된 `local-data/disk-alert-runs/YYYY-MM-DD.log`에 저장합니다. 경고 전송/중복 억제는 정상 실행(작업 종료 코드 0), 조회/전송 오류는 실패(1)로 처리합니다. 기존 이름의 작업이 있으면 자동 덮어쓰지 않습니다. Mac 등록과 실행 로그의 보관 정책은 별도 작업입니다.

2026-11-03 현재 Windows PC에 등록 후 시험 실행한 결과 종료 코드 0과 기준 미만 미전송 로그를 확인했습니다. 작업 스케줄러 등록은 각 PC에서 별도로 수행해야 합니다.

### 운영 스크립트 검사

CI는 Linux Shell 문법과 Unix 디스크 경고를 검사합니다. Windows 전용 스크립트를 변경했다면 저장소 루트에서 PowerShell 7로 다음 검사를 실행합니다. 디스크 테스트는 용량 조회를 예시 값으로 대체해 79%(정상), 80%(경계값 경고), 100%(경고), 없는 경로(오류)를 확인합니다. Slack 전송, 작업 스케줄러 등록, 실제 디스크 용량 변경은 수행하지 않습니다.

```powershell
Get-ChildItem infra -Recurse -Filter *.ps1 | ForEach-Object {
    $tokens = $null
    $parseErrors = $null
    [void][System.Management.Automation.Language.Parser]::ParseFile($_.FullName, [ref]$tokens, [ref]$parseErrors)
    if ($parseErrors.Count -gt 0) { throw ($parseErrors | Out-String) }
}
pwsh -NoProfile -File infra/tests/test-disk-usage.ps1
```

## Mac/Linux 디스크 사용량 검사

호스트 터미널에서 실행합니다. 기본 대상인 `local-data` 폴더는 미리 존재해야 합니다. 다른 폴더를 지정하면 그 폴더가 위치한 파일시스템을 검사합니다.

```sh
sh infra/scripts/check-disk-usage.sh
sh infra/scripts/check-disk-usage.sh /path/to/data 90
```

기본 경고 기준은 80%이며 1~100 정수로 변경합니다. BSD/GNU 공통 옵션인 `df -Pk`의 사용 블록/전체 블록으로 반올림 전 사용률을 계산합니다. 남은 공간은 현재 사용자에게 사용 가능한 용량입니다. APFS 공유 공간이나 예약 블록 때문에 전체-사용 공간과 같지 않을 수 있습니다.

상태·사용률·기준값·사용 가능한 GiB·전체 GiB를 출력합니다. 종료 코드는 정상 0, 오류 1, 기준 이상 경고 2입니다. Slack 전송, 예약 등록, 파일 삭제는 수행하지 않습니다. Docker 안에서 실행하면 호스트가 아닌 컨테이너 파일시스템이 측정되므로 운영 장비에서는 호스트에서 실행해야 합니다.

Linux 컨테이너에서 디스크 조회·정상/경고/오류 처리를 검증했습니다. 실제 Apple Silicon Mac 검증은 별도로 필요합니다. Slack 연결 스크립트는 아래에 설명하며 자동 실행은 후속 작업입니다.

### Mac/Linux Slack 연결

Python 3.10 이상과 표준 라이브러리만 사용합니다. 운영 호스트에서 실행하며, 기본은 미전송 모드입니다.

```sh
python3 infra/scripts/notify-disk-usage.py
python3 infra/scripts/notify-disk-usage.py --threshold 1
# 호스트 프로세스 환경변수에 Webhook을 안전하게 설정한 뒤 명시적으로 활성화
python3 infra/scripts/notify-disk-usage.py --send-slack
```

`--path`, `--threshold`(기본 80), `--cooldown-hours`(기본 6)로 변경합니다. `DISK_ALERT_SLACK_WEBHOOK_URL`을 프로세스 환경변수에서 읽으며 Windows 사용자 환경변수나 `.env`는 자동으로 읽지 않습니다. URL은 저장소·채팅·명령행 인자에 넣지 않습니다.

Slack으로 사용률·기준값·사용 가능한 용량만 전송합니다. 같은 실제 경로의 전송 성공 기록을 `local-data/unix-disk-alerts`에 저장하고 파일 잠금으로 동시 전송을 제한합니다. 실패한 전송은 성공 시각을 갱신하지 않습니다. 상태 파일은 임시 파일에서 원자적으로 교체하지만, 응답 유실이나 전송 후 저장 실패 시 정확히 한 번 전송은 보장하지 않습니다.

종료 코드는 정상 0, 오류 1, 경고 2이며 억제/미전송도 경고 2입니다. 스크립트 실행 시 Unix 파일 권한 마스크 077을 적용합니다. CI의 오프라인 테스트는 Slack 전송을 모의 처리합니다. 실제 Mac 실행, Mac/Linux에서의 채널 수신, 자동 실행은 아직 별도 검증이 필요합니다.

2026-11-03 네트워크 차단 Linux 컨테이너에서 오프라인 테스트 5개(미전송, 정상, 중복 억제/기한 경과, 전송 실패 후 재시도, 잘못된 URL 차단)가 통과했습니다. 실제 디스크 조회를 이용한 정상 및 경고 미리보기도 통과했으며 실제 Slack 메시지는 보내지 않았습니다.

### Mac 자동 검사 설정 준비 (실기기 설치 전)

운영 측 안내에 따른 [M1·8GB 인계 설정](PRODUCTION_GUIDE.md#운영-측-인계-설정--m1-imac메모리-8gb)에 백업 목적지·서비스별 메모리 상한·디스크 경고 권장값을 모았습니다.

`build-macos-disk-agent.py`는 launchd 사용자 에이전트 plist만 생성하며 설치/실행하지 않습니다. Python 3.10 이상을 설치한 대상 Mac의 저장소 루트에서 실행해야 Python과 저장소의 절대 경로가 맞습니다.

```sh
python3 infra/scripts/build-macos-disk-agent.py
```

운영 데이터가 다른 경로에 있거나 기준을 조정할 때는 `--path '/실제/운영 데이터 폴더' --threshold 80 --cooldown-hours 6`을 추가합니다. 세 값은 plist에서 실행 스크립트와 실제 검사기까지 전달됩니다. 기준은 1~100%, 반복 경고 억제 시간은 1~168시간입니다. 기존 plist는 덮어쓰지 않으므로 변경 전 검토·보관하고 새 설정은 대상 Mac에 다시 등록해야 합니다.

기본은 미전송 설정입니다. `local-data/launchd/local.ax-portal-team2.disk-alert.plist`를 생성하고 시작 시 1회 및 매시간 검사를 구성합니다. 같은 파일이 있으면 덮어쓰지 않습니다. 공백/한글 경로는 plist 라이브러리로 처리하며 URL은 plist에 넣지 않습니다.

Mac에서 설치할 때는 생성된 파일을 검토하고 `~/Library/LaunchAgents`에 복사한 뒤 launchd에 등록해야 합니다. 이번 단계에서는 등록하지 않았습니다. 사용자 로그인 동안 동작하는 에이전트이므로 로그아웃 상태의 상시 운영 구성은 별도로 결정해야 합니다. 절전/종료 중 실행을 보장하지 않습니다.

실제 전송용 파일은 `--send-slack` 옵션으로 생성합니다. `run-unix-disk-alert.py`가 프로세스 환경변수에 URL이 없으면 `local-data/disk-alert-webhook.txt`에서 URL 한 줄을 읽습니다. 파일은 해당 사용자 소유의 일반 파일이어야 하고 그룹/다른 사용자 권한이 없어야 합니다(`chmod 600`). Mac에서 비밀값을 직접 입력해야 하며 Windows의 환경변수는 이전되지 않습니다. 비밀 파일을 커밋/공유하지 않습니다. launchd는 일반 터미널의 환경변수를 자동으로 상속한다고 가정하지 않습니다.

실행 출력은 `local-data/unix-disk-alert-runs/agent.stdout.log`, 오류는 `agent.stderr.log`로 기록합니다. 경고와 중복 억제는 예약 실행 성공(0), 조회/전송 오류는 실패(1)로 변환합니다. 이 실행 로그의 용량 제한/보관 정책은 후속 작업입니다. 실제 Mac에서 Python 접근 권한·파일 접근·주기 실행·Slack 수신은 아직 검증하지 않았습니다.
