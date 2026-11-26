# ax-portal-team2

IT Lab AX 해커톤 2팀 저장소.

## Spring 통합 서비스 실행

루트 `compose.yaml`이 `infra/compose.production.yaml`을 불러옵니다. 루트에서 기본 Compose 명령을 실행하면 프론트·Nginx·Spring·NLP·PostgreSQL이 선택됩니다. 두 진입점은 같은 `ax-portal-production` 프로젝트와 데이터 경로를 사용합니다. Docker Compose 2.24.4 이상이 필요합니다.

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
