# 팀 포털 물어보기 연결 실행법

이 문서는 기존 FastAPI 구성용이다. 기본 루트 Compose는 Spring을 실행하므로, 아래처럼 `-f compose.fastapi.yaml`을 명시한다. Spring 통합 실행은 [루트 안내](../README.md)를 따른다.

## 이번에 연결한 범위

React의 실제 포털 화면이 FastAPI 백엔드의 로그인 세션을 사용하고, 백엔드가 사용자 권한을 검사해 로컬 NLP 서비스를 호출합니다. 별도 NLP HTML을 iframe으로 넣은 구조가 아닙니다. PDF 파일만 문서 뷰어 iframe으로 엽니다. 과정·할 일·안드로이드 앱 전체 구현을 뜻하지 않습니다.

- 로그인/승인 대기: 회사 Google 계정은 검증 후 처음에는 승인 대기입니다.
- 물어보기: 등록 답변, PDF 구절, 후보 선택, 답 없음/불만족 전달, 개인정보 패턴 차단입니다.
- 문서: 현재 사용자와 사업이 볼 수 있는 PDF와 쪽별 추출 원문을 표시합니다.
- 지식 관리: 관리자만 질문 종류·예시·답변·PDF·기준값을 수정하고 반영 작업을 확인합니다.
- 사용자 승인: 관리자는 역할과 사업을 부여합니다. 리더는 자기 사업 안의 담당자 승인만 가능합니다.

## Docker 첫 준비

저장소 루트에서 Python3으로 다음을 실행합니다. 기존 실제 비밀값은 덮어쓰지 않습니다.

```console
python scripts/init_portal.py
docker compose --env-file .env -f compose.fastapi.yaml up --build
```

포털 주소는 기본 `http://localhost:8080`입니다. 최초 빌드/모델 다운로드는 시간이 걸립니다. NLP는 내부 네트워크에서만 열고, DB는 기존 loopback 공개 설정을 유지합니다. 실제 Docker/Mac 실행 검증과 설정 검증은 구분합니다.

## 실제 Google 로그인에 필요한 것

Google Cloud의 관련 팀 프로젝트에서 웹 애플리케이션 OAuth 클라이언트를 준비합니다. 등록할 리디렉션 URI는 기본 `http://localhost:8080/auth/google/callback`입니다. 접속 주소를 바꾸면 URI와 PORTAL_PUBLIC_ORIGIN도 정확히 맞춥니다.

클라이언트 JSON을 `local-data/portal-config/google-oauth.json`에 두거나, 환경변수 PORTAL_GOOGLE_CLIENT_ID/PORTAL_GOOGLE_CLIENT_SECRET으로 주입합니다. 이 파일과 .env는 Git에 넣지 않습니다. 비밀값을 채팅·로그·프론트엔드 변수에 붙여 넣지 않습니다.

PORTAL_GOOGLE_ALLOWED_DOMAINS에 허용할 Workspace 도메인을 등록해야 합니다. 도메인/서명/발급 대상/만료/이메일 검증/nonce를 확인합니다. 설정이 없으면 로그인을 명시적으로 중단하며 개발 계정으로 몰래 바꾸지 않습니다.

첫 관리자가 필요하면 운영자가 PORTAL_BOOTSTRAP_ADMIN_EMAILS에 초기 관리자 이메일을 명시합니다. 검증된 해당 계정의 초기 설정에만 적용되며, 첫 방문자를 임의로 관리자로 만들지 않습니다. 초기 관리자는 사업 카탈로그를 등록하고 사용자 승인 화면에서 사업을 배정합니다.

## 필요한 환경변수

- DB_HOST, DB_PORT, DB_NAME, DB_USER, DB_PASSWORD: 기존 PostgreSQL 설정입니다. 구조화된 값으로 URL을 조립해 비밀번호의 특수문자를 처리합니다.
- NLP_SERVICE_TOKEN: 백엔드와 NLP 사이에서만 쓰는 서버 토큰입니다. 생성기로 준비합니다.
- PORTAL_PUBLIC_ORIGIN: 브라우저 접속 출처와 OAuth 리디렉션 기준입니다.
- PORTAL_PUBLISHED_PORT: 호스트 공개 포트입니다. 기본8080입니다.
- PORTAL_AUTH_MODE: 기본 google. development는 개발자가 명시적으로 선택하는 합성 인증입니다.
- PORTAL_GOOGLE_CLIENT_ID, PORTAL_GOOGLE_CLIENT_SECRET, PORTAL_GOOGLE_ALLOWED_DOMAINS: 실제 Google 설정입니다.
- PORTAL_BOOTSTRAP_ADMIN_EMAILS: 운영자가 지정하는 초기 관리자입니다.
- LOCAL_UID, LOCAL_GID: Linux/macOS bind mount 소유자입니다. 초기 생성기가 현재 사용자를 기록합니다.

## 개발용 통합 검증

설치된 Python/Node 환경에서는 `python scripts/run_portal.py --development`로 실행합니다. 준비된 PC용 실행 파일도 명시적으로 development를 선택합니다. 화면에 개발용 인증이라는 표시가 나와야 하며, 이것을 실제 Google 로그인 성공으로 보고하면 안 됩니다.

개발 모드는 SQLite와 합성 계정을 사용합니다. 실제 운영 모드는 PostgreSQL과 Google 인증입니다. 개발 세션을 같은 DB의 Google 모드에서 재사용할 수 없습니다. 종료는 실행 창의 Ctrl+C를 사용하며 이 런처가 시작한 자식 프로세스만 종료합니다.

## 데이터와 협업 경계

기존 dev의 PostgreSQL/로그/백업/디스크 점검 구성을 보존하고 서비스만 추가했습니다. 인증 테이블은 portal_ 접두사를 사용합니다. 사용자/세션/승인은 PostgreSQL, NLP 지식/질문/업로드 파일은 기존 NLP 저장소에 남습니다. 두 저장소를 하나의 PostgreSQL 지식 DB로 완성했다고 주장하지 않습니다.

팀 백엔드에서 인증을 별도로 구현할 경우 이 계약을 흡수해 사용자/세션의 단일 원본을 유지해야 합니다. 백엔드가 보내는 역할·사업·문서/질문 종류 allowlist는 DB에서 계산하며 브라우저 입력을 믿지 않습니다. 원본 시드 CSV5개와 공식 평가 질문은 변경하지 않습니다.
