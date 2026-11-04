# 포털 BFF

FastAPI 동일 출처 서버다. SQLAlchemy 포털 인증 테이블만 생성하며 NLP의 별도 지식 저장소나 기존 클라우드 스키마는 변경하지 않는다.

## 실행

Python 3.10 이상. 저장소 루트 기준:

```powershell
cd backend
python -m pip install -r requirements.lock.txt
python -m portal_backend --host 127.0.0.1 --port 8080
```

`python run.py`도 같은 진입점이다. `--state-file PATH`는 서버 시작 후 `{ready,url,ready_url}` JSON을 원자적으로 기록하고 종료 시 지운다. Google 설정 미완료여도 UI와 `/api/session`은 제공한다. OAuth 코드/상태 보호를 위해 접근 로그는 꺼져 있다. 외부 역방향 프록시도 인증 URL 쿼리를 로그에 남기지 않아야 한다.

## 설정

- `PORTAL_AUTH_MODE`: 기본 `google`. 명시적인 `development`만 합성 계정 로그인을 제공한다.
- `PORTAL_DATABASE_URL`: 기본 PostgreSQL. 미지정 시 `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`를 SQLAlchemy URL.create로 인코딩한다. SQLite는 명시적인 개발/테스트만 허용한다.
- `PORTAL_PUBLIC_ORIGIN`: 기본 `http://localhost:8080`. 브라우저 실제 출처와 정확히 일치해야 한다.
- `PORTAL_NLP_URL`: 기본 `http://127.0.0.1:8081`. 내부 NLP 서비스 주소.
- `NLP_SERVICE_TOKEN`: 서버 전용. NLP portal 모드와 같은 값. 브라우저 환경변수에 넣지 않는다.
- `PORTAL_GOOGLE_CLIENT_ID`, `PORTAL_GOOGLE_CLIENT_SECRET`: 승인된 Google 웹 OAuth 클라이언트. 또는 `PORTAL_GOOGLE_CLIENT_CONFIG_FILE`의 다운로드한 `web` JSON. google-auth로 서명·대상·발급자·만료를 검증한다.
- `PORTAL_GOOGLE_ALLOWED_DOMAINS`: 쉼표 구분 Workspace 도메인. 검증된 이메일 도메인과 hd 모두 일치해야 한다.
- `PORTAL_BOOTSTRAP_ADMIN_EMAILS`: 운영자가 지정한 검증 이메일. 승인 관리자가 없는 초기 구성에만 적용한다. 첫 방문자 자동 관리자는 없다.
- `PORTAL_DEV_USERS_FILE`: 개발 JSON. 기본 `seed/dev_users.json`. 합성 데이터이며 실제 Google 인증이 아니다. 재시작 시 기존 DB 권한을 덮어쓰지 않는다.

자격 증명은 저장소 밖 로컬 무시 설정/시크릿으로만 공급한다. Google 설정이 없으면 `/auth/google/start`는 명확한 503이며 개발 모드로 자동 전환하지 않는다. 실제 Google 로그인은 승인된 자격 증명이 준비되어야 검증할 수 있다.

```powershell
$env:PORTAL_AUTH_MODE='development'
$env:PORTAL_DATABASE_URL='sqlite:///./portal-development.sqlite3'
python -m portal_backend --host 127.0.0.1 --port 8080
python -m unittest discover -s tests -v
```

합성 사업은 JSON에만 있다. 운영 카탈로그는 빈 `seed/businesses.json`에서 시작하며 관리자가 API로 추가한다. 초기 관리자는 사업 권한 없이 생성되므로 사업 등록 후 자신의 권한을 명시적으로 지정해야 한다.

## API

- `GET /api/health`: 최소 백엔드 준비 상태, Google 설정 여부.
- `GET /api/session`: 항상 200. 익명에도 CSRF 토큰을 발급한다. 토큰은 UI에 표시하지 않는다.
- `GET /auth/google/start`, `GET /auth/google/callback`: DB 단일 사용 state, 브라우저 결합, PKCE/nonce. 신규 사용자는 기본 pending/member/사업 없음.
- `POST /api/logout`: DB 세션 폐기.
- 개발 전용 `GET /api/development/users`, `POST /api/development/login {key}`. 로그인 전 `/api/session` CSRF를 사용하고 로그인 후 다시 읽는다.
- `GET /api/admin/users`, `POST /api/admin/users/{id}/approval`: 공유 계약의 사용자/승인 스키마. 허용 목록 생략은 보존, null은 추가 제한 없음, 빈 목록은 모두 거부. 리더는 자기 사업 범위 member 승인만 가능하며 문서/의도 제한을 넓힐 수 없다. 마지막 승인 관리자 강등/승인취소 금지.
- `GET|POST /api/admin/businesses`: 관리자 전용 카탈로그.
- `/api/nlp/...`: 실제 NLP health/examples/documents/ask/admin 지식 API만 허용. demo 로그인/me/logout/정적 루트는 프록시하지 않는다. 승인 사용자만 접근하며 NLP admin 경로는 admin 전용.

모든 변경 요청은 정확한 Origin과 X-CSRF-Token이 필요하다. 세션 쿠키는 HttpOnly/SameSite=Lax이며 HTTPS에서는 Secure다. 불투명 세션은 DB에 해시만 저장하고 로그인 시 교체한다. 세션은 auth_mode에 결합하고 Google 모드에서는 합성 subject를 거부한다. 사용자 관리와 마지막 관리자 계산도 인증 모드별로 격리한다. 권한은 매 요청 DB에서 읽는다. NLP 컨텍스트는 서버가 생성하고 클라이언트 auth/context/cookie를 전달하지 않는다. PDF 바이트/Range/206/416과 multipart 원문을 보존하며 upstream 쿠키와 리다이렉트는 전달하지 않는다.

`frontend/dist`를 동일 출처로 제공한다. 알려진 SPA 경로만 허용하고 빌드 누락은 503이다. `/assets` 경로 및 심볼릭 링크 탈출을 차단한다.

## DB와 테스트

테이블: `portal_users`, `portal_sessions`, `portal_oauth_states`, `portal_businesses`, `portal_guards`. Guard 행 갱신으로 권한 변경 및 마지막 관리자 검사를 직렬화한다. 기존 스키마 변경 마이그레이션은 없다.

```powershell
python -m portal_backend --init-db
python -m portal_backend --bootstrap-admin verified-operator-email
```

부트스트랩 CLI는 명시 목록에 있으며 이미 Google 검증된 계정의 초기 관리자 지정만 허용한다. 이메일 검증을 우회하지 않는다.

`create_app(Settings(...), oauth_provider=대역, nlp_transport=httpx.MockTransport(...))`로 결정적 테스트를 실행한다. 기본 20개 unittest는 읽기전용 합성 fixture와 메모리 SQLite를 사용한다. 추가 PostgreSQL 지속성 테스트 1개는 `PORTAL_TEST_DATABASE_URL`이 없으면 건너뛴다. CI 전용 폐기 가능한 PostgreSQL DB URL을 지정하면 신규 엔진/연결에서 승인, 허용 목록, 로그인 세션과 로그아웃 폐기의 지속성을 확인한다. 실제 운영 DB를 테스트 URL로 지정하면 안 된다. 공급자/NLP 대역 테스트는 실제 Google 인증, 모델 검색 정확도 또는 운영 PostgreSQL 통합 검증이 아니다. 비밀·세션·OAuth 코드를 테스트 출력에 남기지 않는다.
