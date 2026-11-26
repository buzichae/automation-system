# 전체 서비스 로그 14일 보관

명세 「클라우드 → 관측과 안정」의 로그 14일 보관을 위한 호스트 수집기다. DB·Spring·NLP·프론트의 **컨테이너 stdout/stderr**를 한국 날짜별 SQLite 파일로 저장한다. 업무 처리 이력 DB, 컨테이너 내부에만 쓰는 별도 파일, 외부 HTTPS 프록시·Colima 자체 로그는 이 수집 대상에 포함하지 않는다.

운영 Compose의 Docker `local` 드라이버(컨테이너당 10MB × 3)는 짧은 수집 중단을 보완하는 버퍼다. 용량 회전만으로 14일을 보장하지 않으므로, 수집기를 별도로 계속 실행해야 한다. 컨테이너나 Docker 내부 로그 파일을 직접 마운트하지 않고 Docker CLI로 읽는다. 추가 서비스·호스트 포트·Python 패키지는 필요하지 않다.

## 최초 확인

Python 3.10 이상과 Docker CLI가 설치된 **운영 호스트**에서 저장소 루트로 이동한다. Docker/Colima가 실행 중이고 운영 Compose의 네 컨테이너가 있어야 한다. 먼저 `docker context show` 결과가 운영 엔진인지 확인한다. 아래 예시의 `colima`는 실제 확인한 이름으로 바꾼다.

```sh
docker context show

# 선택한 엔진에 대해 기존 Compose 설정과 비밀값을 출력하지 않고 검사
docker --context colima compose --env-file .env.production \
  -f infra/compose.production.yaml -f infra/compose.production.https.yaml config --quiet

# 비어 있는 전용 폴더를 최초 생성. 기존 업무 데이터 폴더를 지정하지 않는다.
python3 -B infra/scripts/collect-portal-logs.py \
  --docker-context colima --output "$PWD/local-data/service-logs" --once -- \
  --env-file "$PWD/.env.production" \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml"
```

HTTPS override를 사용하지 않으면 마지막 `-f ...https.yaml`을 뺀다. 별도 프로젝트 이름을 썼으면 `--` 뒤에 같은 `-p <프로젝트명>`을 추가한다. 모든 실행·조회·갱신에서 동일한 엔진·프로젝트·보관 폴더를 사용한다. `.env.production` 파일 자체나 `config` 전체 출력을 공유하지 않는다.

출력의 `ok: true`, `missing_services: []`, `errors: []`, `clock_skew: false`를 확인한다. 처음에는 Docker 버퍼에 남아 있는 기간의 로그만 가져온다. 설치 이전 14일 전체가 새로 생기는 것은 아니다. 설정·로그 조회 실패는 종료 코드 1이며, 로그 본문·환경 파일·Docker 오류 본문을 진단 출력에 넣지 않는다.

연속 실행은 같은 명령에서 `--once`를 빼면 된다. 기본 10초마다 수집한다. 한 보관 폴더에는 한 프로세스만 실행할 수 있으므로 수동 점검 전 기존 수집기를 중지한다. 터미널 시험 실행은 Ctrl+C로 종료한다.

## 보관 파일과 조회

전용 폴더에는 `YYYY-MM-DD.sqlite3`와 소유 정보·수집 위치·최근 상태 파일이 생긴다. `.portal-log-status.json`은 최근 실행의 성공 여부, 누락 서비스, 오류 분류와 마지막 수집 시각을 확인하는 파일이다. 수집기가 시작하지 못한 경우에는 이 파일의 시각도 갱신되지 않으므로 실행 상태와 함께 확인한다. 파일 이름이 점으로 시작해 기본 Finder 목록에서 안 보일 수 있다.

```sh
cat local-data/service-logs/.portal-log-status.json

# Docker나 실행 중인 컨테이너 없이도 보관 로그 조회 가능
python3 -B infra/scripts/collect-portal-logs.py --read \
  --output "$PWD/local-data/service-logs" --service spring --limit 50

# 한국 날짜를 추가로 지정
python3 -B infra/scripts/collect-portal-logs.py --read \
  --output "$PWD/local-data/service-logs" --day 2026-11-23 --limit 100
```

조회는 최신 기록부터 JSON 한 줄씩 출력한다. 원래 시각(나노초 포함)·서비스·컨테이너 ID·stdout/stderr·본문이 있다. 본문 원본은 SQLite BLOB으로 보존하며, 화면 조회에서만 잘못된 UTF-8 문자를 대체하고 제어 문자를 이스케이프한다. 실제 로그에는 업무 정보가 있을 수 있으므로 로그 폴더·조회 출력을 공개 저장소나 일반 공유 자료에 넣지 않는다. 기본 폴더 `local-data/`는 Git에서 제외돼 있다. Unix에서 새 폴더/파일의 권한은 각각 700/600을 사용한다.

SQLite 파일과 수집 위치를 같은 전용 폴더에 유지한다. 실행 중인 파일을 임의로 편집·삭제하지 않는다. 다른 프로젝트나 Docker context의 보관 폴더를 재사용하면 수집을 거절한다. 다른 파일이 이미 들어 있는 폴더도 최초 보관 폴더로 쓰지 않는다.

## 보관·재시작 동작

- 기본 보관 기간은 **최소 14 × 24시간**이다. `--retention-days`로 늘릴 수 있지만 14 미만은 거절한다. 한국 날짜로 묶기 때문에 경계 날짜는 통째로 보존하며 최대 하루 더 남을 수 있다. 11월 23일 09:30 실행이라면 11월 9일 파일은 남기고 11월 8일 이전의 소유 확인된 파일만 정리한다.
- 현재·미래 날짜, 소유 정보가 다른 SQLite, 무관한 파일, 심볼릭 링크는 삭제하지 않는다. 날짜만 보고 폴더 전체를 지우지 않는다. Docker 수집 실패·누락 서비스·호스트와 Docker 시계 차이 5분 초과 시에는 보관 정리도 보류한다.
- Docker context는 프로세스 시작 때 고정한다. 이후 터미널의 기본 context 변경을 따라가 다른 장비 로그를 섞지 않는다. 수집 기준 시각은 Docker 엔진에서 얻는다.
- 컨테이너별 성공 시각부터 5초 겹쳐 읽는다. 저장 트랜잭션을 먼저 완료하고 수집 위치를 원자적으로 갱신한다. 동일 시각·동일 본문이 실제로 여러 번 나온 경우는 개수를 유지하면서, 재수집 중복은 제거한다. 저장 후 수집 위치 갱신 전에 중단돼도 다음 실행에서 중복 삽입을 막는다.
- 컨테이너 ID가 바뀌어도 이전 파일은 남는다. 수집 중단 사이에 **Docker 회전으로 사라졌거나 컨테이너 삭제 전에 가져오지 못한 로그는 복원할 수 없다.** 10초 폴링과 Docker 버퍼는 무제한 중단을 보장하지 않는다. 수집기는 상시 실행하고, 계획된 교체 때는 아래 마지막 수집 절차를 따른다.
- 기간을 채우려면 충분한 디스크 공간이 필요하다. 이 보관 폴더가 있는 파일시스템을 기존 디스크 사용량/Slack 경고 대상에 포함한다. 용량 부족·권한 오류 시 상태 파일과 실행 상태를 확인하고 공간을 확보한다. 파일 수·용량 제한으로 14일 이전 기록을 강제 삭제하지 않는다.

## Mac 자동 실행 등록

아래 작업은 **배정된 실제 Mac에서 최초 `--once` 성공 후** 수행한다. Python·Docker·저장소·환경 파일의 절대 경로가 해당 Mac 기준으로 기록된다. 생성기는 파일만 만들며 자동 설치하지 않는다. 기존 생성 파일은 덮어쓰지 않는다.

```sh
python3 -B infra/scripts/build-macos-log-agent.py \
  --docker-context colima --output "$PWD/local-data/service-logs" -- \
  --env-file "$PWD/.env.production" \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml"

plutil -lint local-data/launchd/local.ax-portal-team2.logs.plist
mkdir -p "$HOME/Library/LaunchAgents"
# 기존 설치가 있으면 덮어쓰기 전에 내용을 비교한다.
cp -n local-data/launchd/local.ax-portal-team2.logs.plist "$HOME/Library/LaunchAgents/"
launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/local.ax-portal-team2.logs.plist"
launchctl print "gui/$(id -u)/local.ax-portal-team2.logs"
```

설치할 파일의 `ProgramArguments`에 실제 Compose 옵션과 경로가 들어 있는지 검토한다. 비밀번호·토큰은 plist에 넣지 않는다. `KeepAlive`로 수집기 종료 후 재실행하며 Docker가 잠시 중단되면 주기적으로 재시도한다. 출력은 무제한 `agent.log` 대신 `/dev/null`로 보내고 최근 수집 결과는 `.portal-log-status.json`으로 확인한다. 시작 자체의 오류는 `launchctl print`의 상태·마지막 종료 코드와 같은 명령의 수동 실행으로 확인한다.

사용자 LaunchAgent이므로 **로그인한 동안** 실행된다. 로그아웃·장비 종료·절전 중 수집, 로그인 전 Colima/Compose 자동 기동은 이 plist만으로 보장되지 않는다. 운영 측과 상시 가동 방식을 확인하고, 실제 Mac에서 로그인/재시작·Docker 재연결·네 서비스 수집을 검증한다.

## 계획된 컨테이너 교체·삭제 전

`up --force-recreate`나 `down` 직전에 로그가 사라지는 것을 줄이려면 사용자 쓰기를 중지한 뒤, **컨테이너를 삭제하지 않는 `stop`**으로 서비스를 먼저 멈춘다. 운영과 동일한 Compose 옵션을 쓰는 Bash 예시다.

```sh
production=(--env-file "$PWD/.env.production" -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml")
docker --context colima compose "${production[@]}" stop

# 실행 중인 Mac 수집기를 중지한 뒤, 정지한 컨테이너의 마지막 로그를 수집
launchctl bootout "gui/$(id -u)/local.ax-portal-team2.logs"
python3 -B infra/scripts/collect-portal-logs.py --docker-context colima \
  --output "$PWD/local-data/service-logs" --once -- "${production[@]}"
# ok:true 확인 후에만 컨테이너 제거/교체. 데이터·로그 폴더는 유지.
docker --context colima compose "${production[@]}" down

# 승인된 버전 적용·기동 후 수집기 재등록
docker --context colima compose "${production[@]}" up -d --wait --wait-timeout 650
launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/local.ax-portal-team2.logs.plist"
```

마지막 수집이 실패하면 컨테이너를 제거하지 말고 오류부터 해결한다. 수집기 미등록 상태에서는 해당 `bootout`/`bootstrap` 대신 직접 실행한 프로세스를 종료/재실행한다. 위 명령은 로그 보존 단계이며, DB·파일 백업과 마이그레이션 승인 등 전체 업데이트 절차를 대체하지 않는다.

## 검증 기록 — 2026-11-23

- 오프라인 테스트: 네 서비스·두 스트림, 나노초/한국 날짜 경계, 실제 중복과 재수집 구분, 저장 직후 중단, 컨테이너 교체, 오류/시계 차이 시 정리 보류, 14일 경계·무관 파일·소유 정보 보호, 동시 실행 잠금, 조회, Mac plist 생성. Windows Python 3.12와 Linux Python 3.13에서 검증했다. Windows는 심볼릭 링크 권한이 없어 해당 1개만 건너뛰고 Linux에서 확인한다.
- Docker 실행 검증: 기존 서비스/데이터와 분리한 `ax-portal-log-retention-check`의 **테스트 출력용 네 컨테이너**로 stdout/stderr 저장, 재실행 중복 없음, 프론트 컨테이너 교체 전 기록 유지, 수집 프로세스 종료 후 재시작, 컨테이너 전체 삭제 후 조회를 검사했다. 과거 날짜 자료를 주입해 14일 경계와 무관 파일 보존을 확인했다. 실제 14일 경과를 기다린 시험은 아니다.
- 운영 Compose의 서비스·포트·메모리·로그 드라이버는 변경하지 않는다. CI의 빠른 Linux 러너에서 외부 서비스 없이 보관 테스트를 실행한다.

**실제 Mac 설치·상시 수집·14일 운영 증적은 아직 없다.** 운영 도메인 기동 후 실제 네 서비스 로그 수집과 에이전트 재시작을 확인하고, 날짜가 누적된 보관 목록·디스크 경고·최근 성공 시각을 운영 인계 기록에 추가한다.
