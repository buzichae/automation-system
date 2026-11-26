# 데이터 보존 업데이트 절차 — Spring 통합 운영 구성

갱신일: 2026-11-25. 명세 「클라우드 → 복구와 이전」의 버전 올리기 절차다. PostgreSQL·Spring·NLP·Nginx 프론트를 대상으로 11월 4일 DB 전용 초안을 대체한다. 실제 운영 업데이트/복귀 증적은 별도 기록한다.

명령은 저장소 루트의 **Bash** 기준이다. Windows는 Git Bash를 사용한다. 루트 기본 Compose도 Spring 운영 구성이지만, 업데이트 대상이 바뀌지 않도록 운영 파일·환경·프로젝트·Docker context를 명시한다. 기존 FastAPI는 `compose.fastapi.yaml`로 분리했다.

## 적용 조건

이 절차는 PostgreSQL 16과 기존 호스트 폴더를 유지하는 승인된 앱 업데이트를 다룬다. DB 메이저 버전, pgvector/모델/벡터 차원·파일 형식 변경은 담당자의 호환성·변환·복구 계획을 먼저 확정한다. 새 DB 메이저 이미지에 기존 PostgreSQL 폴더를 연결하지 않는다.

CI·팀원 리뷰, 구 이미지 보존, DB·SQLite·PDF 통합 백업과 복구 확인이 준비돼 있어야 한다. Git 커밋 복귀만으로 데이터 마이그레이션이 되돌아간다고 판단하지 않는다.

[Mac 시작 에이전트](MAC_STARTUP_GUIDE.md#상태와-유지보수)가 등록돼 있다면 컨테이너를 수동 정지하기 전에 `bootout`으로 해제하고 진행 중인 기동도 끝났는지 확인한다. 업데이트 중 재로그인/재시도로 서비스가 다시 켜지지 않게 하며, 검증을 마치고 기동을 승인한 뒤 재등록한다.

## 1. 현재 대상·구 버전 보존

```bash
set -euo pipefail
umask 077
read -r -p '운영 Docker context: ' DOCKER_CONTEXT
export DOCKER_CONTEXT
production=(--env-file "$PWD/.env.production" -p ax-portal-production \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml")

test -z "$(git status --porcelain)" || { printf 'Working tree is not clean.\n' >&2; exit 1; }
old_commit=$(git rev-parse HEAD)
release_id=$(date -u +%Y%m%dT%H%M%SZ)
run_dir="$PWD/local-data/upgrades/$release_id"
mkdir -m 700 -p "$run_dir"
printf '%s\n' "$old_commit" > "$run_dir/previous-commit.txt"
docker compose "${production[@]}" config --quiet
docker compose "${production[@]}" ps --all
docker compose "${production[@]}" images

# 다음 빌드에서 기본 태그가 바뀌어도 구 이미지를 찾도록 별도 태그로 보존한다.
for service in db spring nlp frontend; do
  container_id=$(docker compose "${production[@]}" ps --all --quiet "$service")
  test -n "$container_id" || { printf 'Missing container: %s\n' "$service" >&2; exit 1; }
  image_id=$(docker inspect --format '{{.Image}}' "$container_id")
  docker image tag "$image_id" "ax-portal-rollback:$release_id-$service"
done

cat > "$run_dir/rollback-images.yaml" <<YAML
services:
  db:
    image: ax-portal-rollback:$release_id-db
  spring:
    image: ax-portal-rollback:$release_id-spring
  nlp:
    image: ax-portal-rollback:$release_id-nlp
  frontend:
    image: ax-portal-rollback:$release_id-frontend
YAML
```

프로젝트명·환경 파일·추가 파일은 실제 운영에 맞춘다. 태그는 이미지 레이어를 복제하지 않는다. 업데이트/복구 확인 전에 구 이미지/태그를 prune하지 않는다. CPU가 다른 장비로 이 태그만 옮기는 방법은 아니다.

현재 `PORTAL_DATA_DIR` 절대 경로·postgres/nlp의 실제 mount, BASE_PATH, DB/pgvector/모델 버전·예약 설정을 기록한다. 이전 비밀 설정은 승인된 비밀 관리 방식으로 별도 보관하고 일반 작업 기록·Git에 넣지 않는다. 환경 파일을 예시로 덮어쓰지 않는다.

## 2. 변경 검토·쓰기 중지·백업

새 커밋의 Flyway·SQLite·파일 형식·환경변수 변경을 검토하고 기대 결과를 정한다. 예: 완료/확인 이력 유지, 의도한 마감 재계산, 기존 PDF 내용 유지. 적용된 Flyway 파일을 수정해 통과시키지 않는다. 격리 환경에서 빌드·마이그레이션·복구 시간과 호환성을 먼저 확인한다.

운영 프록시를 점검 상태로 전환하고 자동 백업 중복 실행과 관리자/연동 클라이언트 쓰기를 중지한다.

```bash
# 업무 알림·공휴일 갱신도 멈춘다. DB/NLP는 백업에 사용한다.
docker compose "${production[@]}" stop frontend spring
```

NLP 추출/색인 완료와 직접 쓰기 중지를 확인한다. [백업 안내](BACKUP_RESTORE_GUIDE.md)에 따라 공개키 지문과 대상 전용 백업 폴더를 설정한 뒤 실행한다.

```bash
read -r -p '운영 전용 백업 폴더 절대 경로: ' BACKUP_DIR
read -r -p '승인된 GPG 공개키 전체 지문: ' BACKUP_GPG_RECIPIENT
export BACKUP_DIR BACKUP_GPG_RECIPIENT
bash infra/scripts/backup-spring-portal.sh "${production[@]}"
```

이번 파일명·SHA-256·장비 밖 복사를 확인하고 DB 주요 건수/기록, NLP 지식·문서·PDF 수/해시를 기준으로 남긴다. [이전 절차](MIGRATION_GUIDE.md#2-원본-선택사전-기록)의 조회 명령을 사용할 수 있다. 백업/확인 실패 시 다음 단계로 넘어가지 않는다.

백업 후 DB/NLP를 멈추고 [로그 마지막 수집](LOG_RETENTION_GUIDE.md#계획된-컨테이너-교체삭제-전)을 적용한다. 수집기가 실행 중이면 먼저 중지해야 `--once` 잠금을 얻는다. 기존 컨테이너가 모두 남은 상태에서 실행한다.

```bash
docker compose "${production[@]}" stop db nlp
# 등록된 로그 수집기를 운영 방식에 맞게 중지한 뒤 실행
python3 -B infra/scripts/collect-portal-logs.py --docker-context "$DOCKER_CONTEXT" \
  --output "$PWD/local-data/service-logs" --once -- "${production[@]}"
```

로그 폴더는 기존 수집 경로를 사용한다. 기존 데이터·백업·로그·구 이미지를 보존한다. 폴더 삭제, `down -v`, 시드 초기화, 전체 볼륨 정리는 업데이트에 포함하지 않는다.

## 3. 승인 코드 적용·최초 기동

```bash
read -r -p '승인된 새 커밋 SHA: ' new_commit
git fetch origin
git rev-parse --verify "${new_commit}^{commit}"
git switch --detach "$new_commit"
docker compose "${production[@]}" config --quiet

# 최초 검증 중 외부 알림/공휴일 갱신을 실행하지 않는다.
ALERT_SCHEDULER_ENABLED=false HOLIDAY_SYNC_ENABLED=false \
  docker compose "${production[@]}" up -d --build --wait --wait-timeout 650
docker compose "${production[@]}" ps
```

신규 코드에서도 기존 절대 데이터 경로·DB 이름/사용자·폴더 소유권·접속 경로가 유지되는지 **기동 전에** 확인한다. 잘못된 경로의 빈 DB로 시작한 것을 데이터 보존 성공으로 보지 않는다. DB 이미지/모델 변경을 승인 없이 가져오지 말고, 준비한 이미지와 실제 ID/버전을 대조한다.

Spring 시작 시 Flyway가 승인된 신규 마이그레이션을 적용한다. NLP도 저장소 형식 변경이 있을 수 있다. 헬스체크/마이그레이션 실패 시 초기화/복원을 반복하지 않고 예약 작업을 끈 상태로 원인과 변경 데이터를 보존한다. 이미지/모델 준비 시간도 기록한다.

## 4. 검증 후 운영 재개

1. 네 서비스 healthy·이미지 버전·Flyway 상태를 확인한다.
2. 새 사용자 쓰기/검색 검증 전에 DB 업무 데이터와 완료/취소/확인 이력·NLP 지식·PDF를 비교한다. 스키마/업무 규칙 변경 때문에 예상되는 차이는 승인한 기대 결과로 판정한다. DB 전체 바이너리 해시 일치를 요구하지 않는다.
3. 외부 HTTPS·정적 파일·하위 경로·세션·로그아웃 후 차단, 문서/PDF/Range, 검색과 서버 권한 범위를 확인한다. 실제 업무 자료를 임의 처리하지 않고 쓰기 시나리오는 격리 예시 환경에서 확인한다.
4. 실패 시 점검 상태를 유지한다. 통과한 실제 운영에서만 예약 작업·사용자 요청을 재개한다.

위 최초 기동에서는 예약 작업을 일시 비활성화했다. 원래 환경 파일의 승인 값으로 재생성해야 재개된다. 로그 수집기를 아직 재개하지 않은 상태에서 다음을 사용한다.

```bash
docker compose "${production[@]}" stop spring
python3 -B infra/scripts/collect-portal-logs.py --docker-context "$DOCKER_CONTEXT" \
  --output "$PWD/local-data/service-logs" --once -- "${production[@]}"
docker compose "${production[@]}" up -d --no-deps --wait --wait-timeout 120 spring
```

실제 운영에서는 알림/갱신을 담당하는 Spring이 한 곳뿐인지 확인한다. 승인된 환경 파일 값이 false이면 계속 꺼져 있는 것이 맞다. 셸에서 export한 값은 환경 파일보다 우선하므로 함께 확인한다. 리허설에서는 계속 false를 유지한다.

로그 수집기·일일 백업·장비 밖 복사·디스크 Slack 경고를 기존 등록 경로로 재개하고 성공 시각을 확인한다. 사용자 접속과 실제 중단 시간을 기록한다. 저장소 경로를 옮겼다면 Mac plist/Windows 예약 작업도 새 절대 경로로 다시 생성·검토한다.

## 5. 실패 시 복귀

실패 시각·적용 마이그레이션·새 업무 기록 유무를 기록하고 쓰기/예약 작업을 막는다. 실패 상태 DB/파일도 보존한다.

**형식/스키마 변경이 없거나 구 버전 역호환성이 검증된 경우:** 구 커밋·보존한 구 이미지·승인된 이전 환경 설정으로 복귀할 수 있다. 먼저 서비스를 멈추고 마지막 로그를 수집한다. `old_commit`, `run_dir`는 작업 시작 때 기록한 정확한 값이다.

```bash
git switch --detach "$old_commit"
rollback=("${production[@]}" -f "$run_dir/rollback-images.yaml")
docker compose "${rollback[@]}" config --quiet
ALERT_SCHEDULER_ENABLED=false HOLIDAY_SYNC_ENABLED=false \
  docker compose "${rollback[@]}" up -d --no-build --pull never --wait --wait-timeout 650
docker compose "${rollback[@]}" ps
```

`--no-build --pull never`로 보존한 로컬 이미지만 사용한다. 기존 태그가 바뀌었다고 구 이미지를 임의 재빌드하지 않는다. 이후 확인/예약 재개에도 **rollback 배열**을 써야 이미지를 유지한다.

**역호환성이 없거나 불명확한 경우:** 기존 폴더에 구 이미지를 붙이지 않는다. [이전 절차](MIGRATION_GUIDE.md)에 따라 구 버전용 **별도 빈 경로·프로젝트**에 변경 전 암호화 백업을 복구한다. 백업 이후 새 기록은 보존·대조하고 유실/재처리 범위를 합의한 뒤 프록시를 전환한다. Git 복귀는 DB/SQLite 변경을 취소하지 않는다.

## 검증·인계 기록

| 항목 | 실제 수행 후 작성 |
| --- | --- |
| 작업일·실행자·구/신 커밋·이미지 | 실제 운영 업데이트 미실행 |
| DB·pgvector·모델/형식·역호환 근거 | 해당 릴리스 담당자 확인 필요 |
| 백업 파일·해시·장비 밖 복사 | 운영 대상에서 확인 필요 |
| DB·SQLite·PDF 보존·기대 변경 | 운영 대상에서 확인 필요 |
| HTTPS·권한·웹/앱·검색·예약 | 운영 대상에서 확인 필요 |
| 시작/종료·중단/복귀 시간 | 미측정 |
| 성공/실패·복귀 방식·남은 조치 | 실제 수행 후 작성 |

문서 명령 검토와 실제 운영 업데이트/복귀 리허설은 구분한다. Mac 자동 기동·시간 측정도 별도 검증 대상이다. [Compose 기동](https://docs.docker.com/reference/cli/docker/compose/up/), [컨테이너를 보존하는 정지](https://docs.docker.com/reference/cli/docker/compose/stop/), [PostgreSQL 업그레이드](https://www.postgresql.org/docs/16/upgrading.html)를 참고한다.
