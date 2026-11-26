# Mac 로그인 후 기존 포털 복구

명세의 「Docker Compose로 한 대에서 실행, 재시작 후 자동 복구」를 위한 **사용자 로그인 후 포털 컨테이너 복구 구성**이다. 실제 Mac 재부팅 검증의 완료 기록은 아니다. 사용자 LaunchAgent이므로 로그인 전 무인 부팅까지 보장하지 않는다. Colima/Docker의 부팅·로그아웃·절전 운영 방식은 공유 CI를 관리하는 운영 측이 정한다.

생성기는 plist만 만든다. Colima를 시작/정지하거나 프로필·메모리·기본 Docker context·Mac 로그인 정책을 변경하지 않으며, 에이전트를 자동 설치하지 않는다.

## 운영 측 확인과 선행 조건

| 항목 | 확인 |
| --- | --- |
| 실행 계정 | 운영 저장소·Python 3.10 이상·Docker CLI·비공개 환경 파일에 접근 가능한 Mac 로그인 계정 |
| Colima/Docker | CI와 공유하는 승인된 프로필/context. 재부팅 후 해당 Docker 엔진이 준비되는 방식과 순서 |
| 기존 배포 | 같은 context·환경 파일·Compose 프로젝트로 네 서비스가 이미 생성·기동 검증돼 있어야 함 |
| 파일·데이터 | 최초 배포 때 지정한 호스트 폴더·UID/GID·모델 캐시·비밀 환경 파일을 유지 |
| 접속 | 운영 TLS 프록시의 기동도 운영 측이 확인. 앱 healthy만으로 외부 HTTPS 성공을 판정하지 않음 |

실제 Mac에서 확인한다. 다른 조의 프로필이나 공용 CI 서비스를 임의로 재기동하지 않는다.

```sh
command -v python3 docker
docker context ls
docker --context '<승인된 context>' info --format '{{.ServerVersion}}'
```

Docker context는 실행 계정의 기본 `~/.docker`에서 비대화형으로 연결 가능해야 한다. 실행기는 `--context`를 항상 명시하고 상속된 `DOCKER_HOST`·TLS·`DOCKER_CONFIG` 및 `COMPOSE_FILE`·`COMPOSE_PROJECT_NAME`·`COMPOSE_ENV_FILES`·`COMPOSE_PROFILES`를 제거한다. 환경 파일 자체의 프로젝트 설정과 명시한 `-p` 등은 선택한 운영 구성에 맞춰 사용한다.

## 같은 실행기로 수동 확인

아래 명령은 **선택한 프로젝트의 기존 컨테이너를 실제로 시작**한다. 운영 측이 기동을 승인한 환경에서 실행한다. 수동 정지 상태도 시작하므로 유지보수 중에는 실행하지 않는다.

```sh
python3 -B infra/scripts/run_portal_startup.py \
  --docker "$(command -v docker)" --docker-context '<승인된 context>' \
  --wait-timeout 650 -- \
  --env-file "$PWD/.env.production" -p ax-portal-production \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml"
```

실제 프로젝트 이름·경로로 바꾼다. 로컬 HTTP 시험은 HTTPS override만 뺀다. Compose 옵션을 생략하면 `.env.production`과 운영 Compose를 명시적으로 사용한다. 비밀번호·토큰은 명령줄에 넣지 않는다.

실행 순서는 Docker 응답 → `config --quiet` → 기존 네 컨테이너 존재 확인 → `compose start db nlp spring frontend` → 네 서비스 모두 `running`·`healthy` 확인이다. `start`는 기존 컨테이너를 시작하는 명령이다. 빌드·이미지 다운로드·컨테이너 생성/재생성·시드 입력·삭제는 수행하지 않는다. 기존 컨테이너가 없으면 실패로 기록하고 최초 배포 절차를 기다린다. [Docker start 문서](https://docs.docker.com/reference/cli/docker/compose/start/)

최소 지원 Compose 2.24.4의 `start`에는 `--wait`가 없으므로, 실행기가 `ps --all --format json`으로 상태를 최대 650초(변경 가능) 확인한다. Docker 조회 한 번은 15초, 시작 명령은 60초의 제한을 둔다. 명령이 제한을 넘기면 Docker CLI/Compose 자식 프로세스를 정리하고 실패로 기록한다. 컨테이너 자체를 정지하는 동작은 아니다.

## 대상 Mac에서 생성·등록

수동 확인과 같은 인수로 생성한다. 이 단계는 파일만 만들며 Docker를 호출하지 않는다. 저장소·Python·도구의 절대 경로가 대상 Mac 기준으로 들어가므로 Windows에서 만든 plist를 그대로 복사하지 않는다.

```sh
python3 -B infra/scripts/build-macos-startup-agent.py \
  --docker "$(command -v docker)" --docker-context '<승인된 context>' \
  --wait-timeout 650 -- \
  --env-file "$PWD/.env.production" -p ax-portal-production \
  -f "$PWD/infra/compose.production.yaml" -f "$PWD/infra/compose.production.https.yaml"

plutil -lint local-data/launchd/local.ax-portal-team2.startup.plist
```

인수와 `HOME`을 검토한 뒤 아래 최초 등록을 수행한다. 기존 생성/설치 파일이 있으면 덮어쓰거나 재등록을 반복하지 말고 보관·비교한 뒤 교체한다. **등록 직후에도 실행되며**, 로그인 시 실행되는 `RunAtLoad`와 실패 시 재시도하는 `KeepAlive.SuccessfulExit=false`, 재실행 속도를 제한하는 `ThrottleInterval=60`을 사용한다. 재시도의 정확한 시각은 보장하지 않는다. [Apple LaunchAgent 안내](https://developer.apple.com/library/archive/documentation/MacOSX/Conceptual/BPSystemStartup/Chapters/CreatingLaunchdJobs.html)

```sh
mkdir -p "$HOME/Library/LaunchAgents"
cp -n local-data/launchd/local.ax-portal-team2.startup.plist "$HOME/Library/LaunchAgents/"
launchctl bootstrap "gui/$(id -u)" "$HOME/Library/LaunchAgents/local.ax-portal-team2.startup.plist"
launchctl print "gui/$(id -u)/local.ax-portal-team2.startup"
```

성공하면 실행기는 종료하며 상시 감시 프로세스로 남지 않는다. 같은 로그인 세션에서 이후 발생한 서비스 장애는 기존 Docker 재시작 정책과 로그/디스크 관찰로 확인한다. 이 에이전트가 Colima 자체를 살려 주는 것은 아니다.

## 상태와 유지보수

```sh
python3 -m json.tool local-data/startup-runs/status.json
launchctl print "gui/$(id -u)/local.ax-portal-team2.startup"
```

상태에는 최근 시도·완료 UTC 시각, `result`·`stage`·정해진 오류 분류, 마지막 성공 시각만 원자적으로 기록한다. 비밀번호·토큰·원시 Docker 출력·프로필 내용은 기록하지 않는다. 실패해도 마지막 성공 시각은 유지되므로 **오늘의 기동 결과인지** 확인한다. 같은 저장소에서 중복 호출하면 두 번째는 종료 코드 75로 끝난다.

| 단계/오류 | 조치 |
| --- | --- |
| `docker` 실패 | 승인 context/도구 경로와 운영 측 Colima 기동 상태 확인. 다른 프로필로 자동 전환하지 않음 |
| `config` 실패 | 선택한 환경 파일·필수값·Compose 경로 확인 |
| `missing_containers` / `unexpected_containers` | 프로젝트·기존 컨테이너를 확인. 이 도구로 새 빈 배포를 만들지 않음 |
| `start` 실패 | 대상 컨테이너의 상태·데이터 폴더 접근·포트 충돌 등을 운영 계정에서 진단 |
| `services_not_healthy` | 네 서비스 로그·메모리·모델 준비 상태 확인. 자동 초기화/재빌드하지 않음 |
| 상태가 오래되거나 없음 | Python 시작/권한·상태 파일 경로와 launchctl 마지막 종료 코드 확인 |

새 버전/환경 변경을 적용하는 도구가 아니다. 기존 컨테이너에 새 코드·설정이 반영되는 일은 [데이터 보존 업데이트 절차](UPGRADE_GUIDE.md)에서 수행한다. 수동 정지/업데이트/복구 중에는 **먼저** 아래처럼 자동 시작 에이전트를 해제해 재로그인/재시도가 정지한 서비스를 다시 켜지 않도록 한다. 진행 중인 기동이 끝났는지도 확인한다.

```sh
launchctl bootout "gui/$(id -u)" "$HOME/Library/LaunchAgents/local.ax-portal-team2.startup.plist"
```

작업이 끝나고 기동을 승인한 뒤 같은 파일을 `bootstrap`으로 재등록한다. 경로나 설정을 바꿨다면 기존 파일을 보관하고 새로 생성·검토·등록한다. 로그 수집기의 교체 전 마지막 수집 절차도 별도로 유지한다.

## 실제 재부팅 확인 — 운영 측 수행

1. 공유 CI 운영자와 재부팅 시점·실행 계정 로그인·Colima 준비 방식을 확인한다.
2. 재부팅 후 승인한 Docker context의 엔진, 앱 복구의 **새 성공 시각**, 네 서비스 healthy를 확인한다.
3. 기존 계정으로 로그인해 업무 데이터와 업로드 PDF가 유지되는지 확인한다. 재부팅 전 로그인 세션의 지속까지 성공 조건으로 가정하지 않는다.
4. 운영 HTTPS 접속과 백업·로그·디스크 에이전트의 등록/최근 결과를 각각 확인한다. 09:30 일일 백업은 실제 다음 실행도 확인한다.
5. Mac/ARM64·실행 커밋·재부팅/로그인 시각·복구 소요 시간·결과·미해결 사항을 기록한다. 장비 정보와 원시 로그의 비밀값은 공유 자료에서 제외한다.

사용자 로그인 전 자동 복구가 필요한 운영 방식은 운영 측의 장비 서비스 설정이 추가로 필요하다. 이 사용자 에이전트 준비와 로컬 시험만으로 「Mac 재부팅 후 전체 자동 복구」를 완료로 표시하지 않는다.

## 로컬 검증 — 2026-11-25

네트워크를 차단한 Linux Python 3.13 컨테이너에서 새 복구 검사 11개를 포함한 Unix 검사 30개가 통과했다. 실제 시험용 Docker 실행 파일을 호출해 context/환경·공백/한글 경로·Compose 선택 전달, Docker 지연·설정 오류·누락/중복 컨테이너·시작 실패·비정상 건강 상태·명령 시간 초과·동시 실행·마지막 성공 보존을 확인했다. Docker 응답은 시험 자료이며 실제 운영 Docker/Colima/launchctl은 호출하지 않았다. Windows에서 보관한 Compose 2.24.4와 현재 Compose 5.6.1의 CLI 도움말로 `start`와 JSON `ps` 옵션도 확인했다.

실제 Mac 등록·재부팅·로그인·공유 CI와의 동시 운영은 아직 검증하지 않았다. 새 검사는 기존 CI의 `test_unix_*.py` 대상에 포함된다.
