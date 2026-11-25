# Mac 일일 통합 백업 예약

DB와 업로드 파일을 기존 `backup-spring-portal.sh`로 백업하는 사용자 LaunchAgent다. 기본 일정은 팀이 선택한 **매일 오전 09:30, 대상 Mac의 시스템 시간대 기준**이다. 명세의 필수 요건은 일일 백업·장비 밖 복사·복구 절차이며, 09:30과 launchd는 팀의 구현 선택이다.

생성기는 plist 파일만 만든다. 등록·실행·Mac 시스템 설정 변경은 하지 않는다. 아래 설치는 **실제 운영 Mac에서 운영 측이 수행**한다. 개발 Windows의 예약 작업이나 Linux에서의 테스트를 Mac 등록 완료로 취급하지 않는다.

## 대상 Mac 준비

저장소 루트에서 Python 3.10 이상, Docker CLI/Compose, Bash, GnuPG를 확인한다. Apple Silicon의 Homebrew 경로를 가정하지 말고 해당 실행 계정에서 실제 경로를 확인한다.

```sh
command -v python3 docker gpg bash
docker context show
date '+%Z %z'
```

운영 측이 승인한 Docker context와 `.env.production`, 실행 중인 DB·NLP, 백업 전용 폴더를 준비한다. 한국 시간 09:30을 원하면 Mac 시스템 시간대도 한국 시간인지 확인한다. 도구가 시간대를 바꾸지는 않는다.

공개키는 **에이전트 실행 계정의 기본 `~/.gnupg` 키 저장소**에 준비하고 전체 지문을 대조한다. 개인키를 plist나 저장소에 넣지 않는다. Docker context도 같은 계정의 기본 `~/.docker` 설정에서 사용할 수 있어야 한다. 터미널의 별도 `GNUPGHOME`·`DOCKER_CONFIG`·`DOCKER_HOST`·TLS 변수는 예약 실행의 전제로 사용하지 않는다. 도구는 이들 변수를 제거하고 명시한 context와 도구 경로를 사용한다.

백업 목적지는 운영 Mac의 Drive 동기화 폴더 안에 만든 전용 하위 폴더로 정한다. 시험에는 일반 로컬 폴더를 사용할 수 있다. 원본 PostgreSQL/NLP 데이터 폴더를 Drive로 직접 동기화하지 않는다.

## 먼저 같은 실행기로 수동 확인

값을 실제 Mac 기준으로 바꾼다. 공개키 지문은 공개 정보이며 명령/생성 plist에 들어간다. 비밀번호·서버 토큰·개인키는 입력하지 않는다. 아래 명령은 **실제 백업 1회를 실행**한다.

```sh
python3 -B infra/scripts/run_portal_backup.py \
  --backup-dir '/실제/Drive 동기화/팀2 백업' \
  --recipient '<공개키 전체 지문>' \
  --docker-context '<승인된 context>' \
  --docker "$(command -v docker)" --gpg "$(command -v gpg)" --bash "$(command -v bash)" \
  --retention-days 14 -- \
  --env-file "$PWD/.env.production" \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml"
```

HTTP 로컬 시험은 HTTPS override만 빼고 같은 환경/프로젝트로 실행한다. 사용자 지정 프로젝트를 기동했다면 `--` 뒤에 같은 `-p <프로젝트명>`을 추가한다. `--` 뒤 옵션이 없을 때도 개발 구성이 아니라 `.env.production`과 운영 Compose를 **명시적으로** 선택한다. 예약 생성에도 수동 성공한 것과 같은 옵션을 사용한다.

실행기는 `BACKUP_DIR`·`BACKUP_GPG_RECIPIENT`·`BACKUP_RETENTION_DAYS`를 백업 프로세스에 직접 전달한다. 원래 Bash 스크립트의 암호화·보관 기간·실패 시 기존 백업 보존 규칙은 [백업·복구 안내](BACKUP_RESTORE_GUIDE.md)를 따른다. 기본 보관 기간 14일은 운영 정책에 맞춰 조정한다. 이 도구는 Drive 동기화 완료를 판정하지 않는다.

## 매일 09:30 예약 파일 생성·등록

수동 확인과 같은 인수를 생성기에 전달한다. 아래 명령은 **파일만 생성**하며 백업을 시작하지 않는다.

```sh
python3 -B infra/scripts/build-macos-backup-agent.py \
  --backup-dir '/실제/Drive 동기화/팀2 백업' \
  --recipient '<공개키 전체 지문>' \
  --docker-context '<승인된 context>' \
  --docker "$(command -v docker)" --gpg "$(command -v gpg)" --bash "$(command -v bash)" \
  --retention-days 14 --hour 9 --minute 30 -- \
  --env-file "$PWD/.env.production" \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml"

plutil -lint local-data/launchd/local.ax-portal-team2.backup.plist
```

`ProgramArguments`의 목적지·공개키 지문·도구·context·Compose 경로와 `StartCalendarInterval`의 시각을 검토한다. 기본적으로 등록 직후 실행하지 않으며, 실패 후 무한 재시작도 하지 않는다. 기존 생성 plist는 덮어쓰지 않는다.

아래는 기존 설치가 없는 최초 등록용이다. 이미 같은 이름의 파일/에이전트가 있으면 복사/등록을 반복하지 말고 내용을 비교한다.

```sh
mkdir -p "$HOME/Library/LaunchAgents"
cp -n local-data/launchd/local.ax-portal-team2.backup.plist "$HOME/Library/LaunchAgents/"
launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/local.ax-portal-team2.backup.plist"
launchctl print "gui/$(id -u)/local.ax-portal-team2.backup"
```

설정이나 저장소/Python/도구 위치를 바꿀 때는 기존 생성/설치 파일을 검토·보관하고 에이전트를 `launchctl bootout`으로 해제한 뒤 새 파일을 생성·등록한다. 새 파일을 만드는 것만으로 이미 등록된 예약이 바뀌지는 않는다. 비밀번호·토큰은 plist 대신 기존 비공개 Compose 환경 파일에서 읽는다.

## 성공·실패 확인

```sh
python3 -m json.tool local-data/backup-runs/status.json
launchctl print "gui/$(id -u)/local.ax-portal-team2.backup"
```

| 상태 | 확인할 내용 |
| --- | --- |
| `result: success`, `exit_code: 0` | 통합 백업 스크립트가 성공. 목적지의 새 암호화 파일도 확인 |
| `result: failed` | 해당 실행 실패. context·Docker/도구 경로·기본 키 저장소의 공개키·목적지 쓰기 권한·DB/NLP 상태를 확인 |
| `last_success_at_utc` | 실패 후에도 유지되는 마지막 성공 시각. 오늘의 실행인지 확인 |
| `result: running` | 진행 중 또는 프로세스 중단 후 남은 기록일 수 있음. 실제 실행 상태와 완료 시각 확인 |
| 파일 없음/시각 갱신 없음 | 아직 실행되지 않았거나 Python 시작·경로·상태 폴더 접근 실패 가능. launchctl의 마지막 종료 코드와 같은 명령 수동 실행으로 확인 |

시각은 UTC로 기록한다. 예약 시각은 Mac 시스템 시간대 기준이므로 한국 시간과 비교할 때 변환한다. 상태 파일은 최근 실행 하나와 마지막 성공 시각만 원자적으로 교체하며 무제한 로그를 만들지 않는다. 경로·키 지문·자식 프로세스 출력·비밀번호는 상태에 기록하지 않는다. 실패 상세가 필요하면 같은 실행 계정에서 [원래 백업 명령](BACKUP_RESTORE_GUIDE.md#백업-대상-선택)을 수동 진단하고 비밀값이 들어갈 수 있는 원시 출력을 공유하지 않는다.

같은 저장소의 실행기를 동시에 호출하면 두 번째는 종료 코드 75로 끝나고 기존 상태를 덮어쓰지 않는다. 원래 Bash 스크립트를 직접 실행하거나 별도 체크아웃에서 실행한 백업까지 잠그는 기능은 아니므로, 운영 백업은 한 계정·한 예약으로 관리한다. 실행기가 강제 종료되면 `running`이 남을 수 있다. 잠금은 백업 자식 프로세스에도 전달하며 진행 중인 백업이 있는지 확인한 뒤 재시도한다. 실패 정리는 원래 스크립트의 정상 오류 종료 범위이며 강제 전원 종료까지 보장하지 않는다.

사용자 LaunchAgent는 로그인 세션에 등록한다. 로그아웃/재시작 전후 운영 계정 로그인과 Colima/Compose 기동을 운영 측이 확인해야 한다. Apple 문서에 따르면 달력 예약은 절전 중 놓친 실행을 깨어난 뒤 한 번 실행하지만, 전원이 꺼져 있던 실행은 다음 예약까지 실행되지 않는다. 상시 운영을 위해 절전/종료·Docker 준비 상태를 함께 관리한다. [Apple 예약 작업 안내](https://developer.apple.com/library/archive/documentation/MacOSX/Conceptual/BPSystemStartup/Chapters/ScheduledJobs.html)

## 검증 범위와 남은 운영 확인

로컬에서는 실제 Docker/GPG/launchctl 없이 일정·경로/설정 전달·실패 기록·마지막 성공 보존·중복 실행 차단·기존 plist 보호를 검사한다. 실제 백업/복구 증거는 기존 리허설 기록과 구분한다. **실제 Mac의 예약 실행, 로그인/부팅 복구, Drive 동기화·장비 밖 접근과 복구는 아직 검증하지 않았다.** 운영 측은 등록 후 첫 09:30 실행의 상태·파일·동기화 완료와 복구 결과를 기록한다.

2026-11-25: 네트워크를 차단한 Linux Python 3.13 컨테이너에서 백업 예약/실행기 검사 8개와 기존 Unix 디스크 검사 11개, Windows Git Bash/Python 3.12에서 기존 통합 백업 검사 6개가 통과했다. 실행기 검사는 실제 Bash 자식 프로세스에 테스트 설정을 전달하지만 백업 본체는 시험용 스크립트이며 Docker/GPG/Drive에 연결하지 않는다. 생성 파일을 Mac에 설치한 증거는 아니다. 예약 검사는 기존 CI의 `test_unix_*.py` 대상에 포함된다.
