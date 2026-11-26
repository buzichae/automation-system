# 운영 Compose 암호화 백업·복구

저장소 루트의 Bash에서 실행한다. Windows는 Git Bash를 사용한다. 운영 구성 준비는 [운영 안내](PRODUCTION_GUIDE.md)를 따른다. Docker Compose와 GnuPG가 필요하며 백업 대상의 `db`·`nlp` 서비스가 실행 중이어야 한다.

운영 측은 운영 Mac의 Google Drive 동기화 폴더를 목적지로 사용할 예정이며, 시험은 일반 로컬 폴더로 진행해도 된다고 안내했다. 개발 단계에서 별도 공유 저장소를 만들 필요는 없다. `BACKUP_DIR`로 목적지를 바꾸며 실제 Drive 동기화·운영 일일 예약은 운영 측 적용 후 확인한다. GPG·공개키는 현행 도구의 암호화 방식이며 명세가 특정 도구를 지정한 것은 아니다. [운영 인계 설정](PRODUCTION_GUIDE.md#운영-측-인계-설정--m1-imac메모리-8gb)에 설정 위치와 권장값을 정리했다.

## 백업 대상 선택

`backup-spring-portal.sh`의 인수는 Docker Compose의 전역 옵션으로 그대로 전달한다. DB 덤프·덤프 목록 검사·NLP 스냅샷에 모두 같은 환경 파일과 프로젝트를 사용한다. 옵션이 없으면 기존 세 파일의 개발 구성을 사용하며 `SPRING_LOCAL_ENV_FILE`도 계속 지원한다.

운영 구성:

```sh
export BACKUP_DIR='<운영 백업 전용 폴더의 절대 경로>'
export BACKUP_GPG_RECIPIENT='<운영 측과 대조한 공개키 전체 지문>'
export BACKUP_RETENTION_DAYS=14

docker compose --env-file .env.production -f infra/compose.production.yaml ps
bash infra/scripts/backup-spring-portal.sh \
  --env-file .env.production -f infra/compose.production.yaml
```

사용자 지정 프로젝트 이름으로 기동했다면 백업에도 동일한 `-p`를 붙인다. 공백을 포함한 경로는 따옴표로 감싼다.

`BACKUP_*`는 백업을 실행하는 호스트 셸에 전달해야 한다. Compose의 `--env-file`은 이 셸에 변수를 자동으로 내보내지 않으므로 `.env.production`에 적는 것만으로 백업 경로가 설정되지는 않는다. 예약 작업에도 같은 실행 환경을 지정한다.

Mac의 매일 09:30 예약 파일 생성·설정 전달·실행 상태 확인은 [Mac 일일 통합 백업 예약](MAC_BACKUP_GUIDE.md)을 따른다. 설정을 작성하는 것과 실제 Mac에 등록해 동기화까지 확인하는 것은 별도 단계다.

```sh
bash infra/scripts/backup-spring-portal.sh \
  --env-file 'local-config/operator env/production.env' \
  -p ax-portal-production -f infra/compose.production.yaml
```

`BACKUP_DIR`는 개발·운영·다른 프로젝트마다 별도 폴더로 지정한다. 이 도구가 만든 `spring-portal-*.tar.gz.gpg` 중 보관 기간이 지난 파일은 **새 백업이 성공한 뒤에만** 해당 폴더에서 정리한다. 암호화·스냅샷이 실패하면 오류로 종료하고 불완전 파일과 임시 평문을 정리하며 기존 백업은 보존한다. 보관 일수의 기준은 파일 수정 시각이다.

백업 실행 계정에는 운영 측이 제공한 공개키를 가져오고 지문을 확인한다. 복호화 개인키는 운영 측이 별도 보관한다. 공개키만 가진 실행 계정은 암호화 파일을 복호화할 수 없다. 운영의 `BACKUP_DIR`를 장비 밖 저장소에 동기화하는 경우 실제 동기화 완료도 확인한다. 파일이 로컬 동기화 폴더에 생겼다는 사실만으로 장비 밖 복사 완료를 판단하지 않는다.

## 포함 범위

암호화 파일을 복호화하면 다음 두 항목이 나온다.

| 항목 | 내용 |
| --- | --- |
| `postgres.dump` | Spring PostgreSQL의 스키마·데이터·시퀀스. `pg_dump --format=custom --no-owner --no-acl` |
| `nlp-state.tar.gz` | SQLite 온라인 스냅샷과 그 시점에 등록된 업로드 PDF. 질의·감사 이력과 사업 ID 연결도 SQLite에 포함 |

환경 파일 및 그 안의 DB 접속 비밀번호·`NLP_SERVICE_TOKEN`·시험용 로그인 비밀번호, GPG 키, 모델 및 벡터 캐시는 포함하지 않는다. DB에 저장된 업무 데이터·설정은 덤프에 들어간다. 복구 장비의 환경 파일·공개 모델 준비는 별도 절차다. DB 역할·소유권·ACL까지 재현하는 백업은 아니다.

원본 서비스는 중단하지 않는다. PostgreSQL과 NLP는 각각 일관된 스냅샷이지만 두 저장소의 촬영 시각은 서로 다를 수 있다. 정확히 같은 업무 시점이 필요한 이전에서는 쓰기를 멈춘 뒤 백업한다.

## 빈 운영 구성에 복구

아래는 **기존 프로젝트와 다른 이름·포트·새 빈 데이터 폴더**에 복구하는 절차다. 현재 운영 폴더나 실행 중인 NLP 폴더에 덮어쓰지 않는다. 실패 후 재시도할 때도 기존 폴더를 지우거나 `--clean`으로 초기화하지 말고 원인을 확인해 별도 빈 대상을 준비한다.

1. 신뢰할 수 있는 팀 백업, 복호화 키, 해당 백업과 호환되는 코드·이미지를 준비한다. PostgreSQL은 현재와 같은 16 계열을 사용한다.
2. `.env.restore-rehearsal`에 복구용 비밀번호·토큰·포트와 **새 절대 `PORTAL_DATA_DIR`**를 설정한다. 같은 경로를 셸 변수 `restore_data_dir`에도 입력한다. 기존 환경 파일을 덮어쓰지 않는다.
3. macOS/Linux에서는 NLP 폴더 소유자와 `LOCAL_UID`·`LOCAL_GID`를 맞추고 Colima 공유 경로를 확인한다.
4. 복구 검증 동안 `ALERT_SCHEDULER_ENABLED=false`, `HOLIDAY_SYNC_ENABLED=false`로 두고 실제 Webhook·공휴일 API 키를 비워 둔다. 원본과 대상에서 중복 알림/갱신을 실행하지 않는다.

아래 배열은 HTTP 격리 리허설 예시다. 실제 HTTPS 대상이면 `restore_compose`에 `-f infra/compose.production.https.yaml`도 추가하고 승인된 호스트/포트를 설정한다. [장비 이전 절차](MIGRATION_GUIDE.md)에서 시작했다면 그 문서와 같은 context·환경 파일·프로젝트·Compose 파일을 사용한다. 매 명령에서 배열을 임의로 바꾸지 않는다.

개인키는 운영 측이 장비 밖에서 관리한다. 아래 `gpg` 명령은 키 사용이 승인된 복구 환경에서 수행한다. 별도 복구 장비에서 복호화했다면 평문 임시 자료만 승인된 방식으로 전달하고, 키를 앱 데이터 폴더/저장소에 복사하지 않는다.

```sh
umask 077
archive='<암호화 백업의 절대 경로>'
restore_data_dir='<.env.restore-rehearsal의 PORTAL_DATA_DIR와 같은 새 절대 경로>'
restore_dir=$(mktemp -d)
restore_compose=(--env-file .env.restore-rehearsal \
  -p ax-portal-restore-rehearsal -f infra/compose.production.yaml)

# 기존 내용이 있으면 작업을 중단한다. 자동 삭제하지 않는다.
for folder in "$restore_data_dir/postgres" "$restore_data_dir/nlp/state"; do
  mkdir -p "$folder"
  if test -n "$(find "$folder" -mindepth 1 -maxdepth 1 -print -quit)"; then
    printf 'Restore target is not empty: %s\n' "$folder" >&2
    exit 1
  fi
done

gpg --output "$restore_dir/portal.tar.gz" --decrypt "$archive" &&
  tar -xzf "$restore_dir/portal.tar.gz" -C "$restore_dir" postgres.dump nlp-state.tar.gz
```

복호화와 압축 해제가 성공했을 때만 다음으로 진행한다. GnuPG 키는 이 명령이 만든 임시 폴더에 복사하지 않는다. 덤프는 Spring을 띄우기 전에 빈 DB에 적용한다.

```sh
docker compose "${restore_compose[@]}" up -d --wait db

table_count=$(docker compose "${restore_compose[@]}" exec -T db sh -c \
  'exec psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -X -At -v ON_ERROR_STOP=1 -c "SELECT count(*) FROM information_schema.tables WHERE table_schema=current_schema()"')
test "$table_count" = 0 || { printf 'Database is not empty.\n' >&2; exit 1; }

docker compose "${restore_compose[@]}" exec -T db sh -c \
  'exec pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --single-transaction --exit-on-error --no-owner --no-acl' \
  < "$restore_dir/postgres.dump"
```

복원 성공 후, NLP가 아직 정지된 상태에서 SQLite와 PDF를 배치한다. 잘못된 백업의 경로나 링크를 그대로 풀지 않도록 신뢰할 수 있는 팀 아카이브만 사용한다.

```sh
mkdir "$restore_dir/nlp-state"
tar -xzf "$restore_dir/nlp-state.tar.gz" -C "$restore_dir/nlp-state"
cp -R "$restore_dir/nlp-state/." "$restore_data_dir/nlp/state/"

ALERT_SCHEDULER_ENABLED=false HOLIDAY_SYNC_ENABLED=false \
  docker compose "${restore_compose[@]}" up -d --build --wait --wait-timeout 650
docker compose "${restore_compose[@]}" ps
```

자동 예시 시드 명령은 실행하지 않는다. 모델 캐시가 없으면 다운로드·검색 인덱스 준비 시간이 들 수 있다. 다음을 확인하고 결과와 시간을 기록한다.

스케줄러는 검증 중 비활성 상태로 유지한다. 실제 운영 전환에서만 원본 Spring 정지·중복 방지를 확인한 뒤 승인된 환경 설정으로 Spring을 재생성한다. 전환·복귀 순서와 전체 시간 측정은 [장비 이전 절차](MIGRATION_GUIDE.md)를 따른다.

- DB 업무 건수, 가능하면 테이블별 데이터 해시와 원본 백업 시점 비교.
- SQLite 무결성·지식 내용·등록 PDF의 SHA-256 비교.
- 복구 환경에서 로그인, 목록·PDF·페이지 조회, Range 206, 권한 없는 요청 차단.
- 원본 프로젝트의 데이터와 상태가 유지되는지 확인.

검증 후 평문 덤프와 압축을 푼 임시 작업 자료는 위치를 확인해 정리하고, 암호화 원본은 보관 정책에 따라 유지한다. 복구 프로젝트를 정지할 때는 같은 `restore_compose`로 `down`을 실행한다. 데이터 폴더 삭제는 정지 명령에 포함하지 않는다.

## 검증 범위

운영 대상 선택·공백 경로·실패 시 기존 백업 보존·보관 기간 정리는 `infra/tests/test_portal_backup.py`에서 외부 서비스 없이 검사하며 CI에 연결했다. 이 테스트의 GPG는 명령 흐름을 검증하는 대역이며, 암호화 자체의 증거는 실제 복구 리허설 결과로 구분한다.

실제 Mac의 일일 예약, 장비 밖 동기화와 완전히 새 장비에서의 전체 복구 시간은 별도 운영 검증으로 남는다.

### 실제 암호화·복구 리허설 — 2026-11-23

Windows Docker Desktop의 Linux 컨테이너와 Git Bash·GnuPG를 사용했다. 코드 기준은 `2679af4`이며 검증용 원본과 복구 대상은 각각 다른 프로젝트·호스트 폴더·포트·접속 비밀번호·서버 토큰을 사용했다. 업무 데이터는 공용 시드와 검증용 PDF만 입력했다.

| 항목 | 결과 |
| --- | --- |
| 백업 대상 | 운영 Compose를 명시한 백업 명령으로 DB·NLP 스냅샷 성공 |
| 실제 암호화 | 검증용 공개키만 가진 저장소에서 암호화, 해당 저장소의 복호화 거절 확인 |
| 실제 복호화 | 별도 테스트 키 저장소로 복호화 성공. 개인키는 백업에 포함되지 않음 |
| PostgreSQL | 빈 DB 확인 후 트랜잭션 복원, 35개 테이블의 데이터 해시 일치 |
| 업무 건수 | 계정 21·과정 20·할 일 480·처리 이력 119건 복구 |
| NLP | SQLite 무결성·5개 테이블의 행 해시 일치. 질의·감사 이력·사업 ID 연결 포함 |
| 문서 | 업로드 PDF 1개의 내용 해시 일치, 목록·PDF·페이지 조회 200, Range 206 |
| 인증·권한 | 새 복구 환경 비밀번호로 로그인 200, 일반 사용자 관리자 API 403, 로그아웃 후 PDF 401 |
| 원본 보존 | 검증 원본의 DB 데이터 해시·NLP 상태·PDF 유지 |
| 자동 검사 | 백업 검사 4개가 Windows Git Bash와 Python 3.13 Linux 컨테이너에서 통과. 설정·덤프·목록 검사·NLP·암호화 실패 단계와 보관 기간 정리 포함 |

이미지와 공개 모델 캐시는 미리 준비했고, 키 저장소도 같은 PC의 서로 다른 테스트 폴더를 사용했다. 운영 키 발급·개인키의 실제 장비 밖 보관·외부 동기화·새 장비 전체 복구 시간의 검증 기록은 아니다. 검증용 Compose 프로젝트는 확인 후 정지하며 데이터 폴더는 보존한다.
