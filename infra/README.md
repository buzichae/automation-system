# 실행·배포·백업 설정

- 담당자: 미정
- 기술 스택: Docker Compose, PostgreSQL 16 + pgvector
- 담당 범위: 실행·배포·백업 설정

## 실행 및 사용 방법

현재는 DB만 실행합니다. 백엔드와 NLP 연결은 이후 추가합니다.

1. 저장소 최상위에서 `.env.example`을 `.env`로 복사합니다.
2. `.env`의 `DB_PASSWORD`를 로컬 개발용 비밀번호로 바꿉니다. 실제 값은 저장소에 올리지 않습니다.
3. 아래 명령으로 설정을 확인하고 DB를 실행합니다.

```sh
docker compose config --quiet
docker compose up -d db
docker compose ps
```

`db`가 healthy 상태이면 연결 준비가 된 것입니다. 오류는 `docker compose logs --tail 100 db`로 확인합니다.

DB 파일은 호스트의 `local-data/postgres/`에 저장되며 Git에서 제외됩니다. `docker compose down`으로 서비스를 종료해도 이 폴더는 유지됩니다. 이 폴더를 삭제하면 데이터가 사라집니다.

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

## CI

`.github/workflows/ci.yml`은 모든 push와 PR에서 다음 검사를 실행합니다. GitHub Actions에서 수동 실행도 가능합니다.

- Frontend: Node.js 22에서 잠금 파일 기반 설치, lint, 운영 빌드, `npm audit` 실행. high 이상 취약점 또는 검사 오류가 있으면 실패합니다.
- NLP: Python 3.13에서 데이터 검증, 기존 오프라인 단위 테스트, Python 패키지 빌드. 모델 다운로드와 임베딩 성능 평가는 포함하지 않습니다.
- Compose: 실제 비밀값 없이 `.env.example`로 루트 설정을 검사하고, NLP 평가용 Compose도 검사합니다.

프론트에는 아직 테스트 명령이 없으므로 단위/E2E 테스트는 포함하지 않습니다. 백엔드 코드 반영 후 백엔드 테스트·빌드·의존성 검사와 공통 업무 규칙 테스트를 추가해야 합니다. NLP 선택 의존성(임베딩)의 취약점 검사도 후속 작업입니다.

이 CI는 배포하거나 main 병합을 자동으로 차단하지 않습니다. 병합 차단은 저장소 관리자가 별도로 필수 검사 규칙을 설정해야 합니다.

## DB 수동 백업

DB가 실행 중인 상태에서 저장소 루트에서 실행합니다. macOS/Linux는 터미널, Windows는 Git Bash를 사용합니다.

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

PostgreSQL 로그를 `local-data/postgres-logs/`에 저장하고 하루 또는 10MB마다 새 파일로 전환합니다. 시간대는 KST입니다. SQL 전체 로깅과 오류 SQL 문장 출력을 끄지만 오류 메시지에도 데이터가 포함될 수 있으므로 로그를 공개하지 않습니다.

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

현재는 수동 Windows 검사만 구현했습니다. Slack 전송, 중복 경고 방지, 예약 실행, Mac용 검사는 후속 작업입니다. Docker 가상 디스크 내부 용량은 호스트 볼륨과 별도이므로 추후 추가 점검이 필요합니다.
