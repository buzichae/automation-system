# ax-portal-team2

IT Lab AX 해커톤 2팀 저장소.

## 물어보기 포털 연결

React 포털 화면과 인증 백엔드가 로컬 NLP 서비스에 연결됩니다. 회사 Google 인증 설정이 없으면 명시적으로 중단하고, 개발 전용 합성 인증과 구분합니다.

- [실행·환경변수·Google 설정](docs/PORTAL_SETUP.md)
- [프론트엔드 화면](frontend/README.md)
- [백엔드 API·인증](backend/README.md)
- [Spring 백엔드 실행·환경변수·메모리](docs/SPRING_BACKEND.md)
- [NLP 모듈·검색 검증](nlp/README.md)
- [통합 의존성](docs/PORTAL_DEPENDENCIES.md)

첫 준비는 `python scripts/init_portal.py`, 이후 `docker compose up --build`입니다. 실제 Google 로그인에는 팀의 웹 OAuth 클라이언트와 허용 도메인 설정이 필요합니다.

이 연결은 물어보기·문서·관련 지식관리/승인 범위입니다. 과정·할 일·Android 앱을 포함한 전체 포털 완성이나 운영 Mac 검증을 뜻하지 않습니다.
