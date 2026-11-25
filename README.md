# ax-portal-team2

IT Lab AX 해커톤 2팀 저장소.

## Spring 통합 서비스 실행

프론트·Nginx·Spring·NLP·PostgreSQL의 운영용 실행 진입점은 `infra/compose.production.yaml`입니다. DB와 업로드는 장비 폴더에 저장하고 모든 서비스에 자동 재기동·헬스체크·메모리 상한을 적용합니다.

먼저 [운영용 준비·전체 환경변수·실행 안내](infra/PRODUCTION_GUIDE.md)에 따라 `.env.production`과 데이터 폴더를 준비한 뒤 저장소 루트에서 실행합니다.

```sh
docker compose --env-file .env.production -f infra/compose.production.yaml up -d --build --wait --wait-timeout 650
```

새 저장소에는 스키마와 빈 NLP 지식만 만들고 업무 예시는 자동 입력하지 않습니다. 기존 개발 데이터의 이전은 별도 백업·복원으로 진행합니다. HTTPS, 운영 측 인증 연계, 실제 Mac·부팅 복구 검증은 배포 안내의 후속 항목입니다.

- [개발용 Spring·NLP·프록시 실행](infra/README.md)
- [Spring 백엔드·환경변수·메모리](docs/SPRING_BACKEND.md)
- [Spring 백엔드 API](docs/SPRING_API.md)
- [Spring 백엔드 의존성 라이선스](docs/SPRING_DEPENDENCIES.md)
- [Spring·NLP 의존성 취약점 CI와 수동 검사](infra/DEPENDENCY_AUDIT_GUIDE.md)
- [NLP 모듈·검색 검증](nlp/README.md)

## 기존 FastAPI 물어보기 포털

루트 `compose.yaml`은 아래의 기존 인증·물어보기 구성입니다. Spring 통합 구성을 실행할 때는 위 운영용 파일을 명시합니다.

React 포털 화면과 인증 백엔드가 로컬 NLP 서비스에 연결됩니다. 회사 Google 인증 설정이 없으면 명시적으로 중단하고, 개발 전용 합성 인증과 구분합니다.

- [실행·환경변수·Google 설정](docs/PORTAL_SETUP.md)
- [프론트엔드 화면](frontend/README.md)
- [백엔드 API·인증](backend/README.md)
- [Spring 백엔드 실행·환경변수·메모리](docs/SPRING_BACKEND.md)
- [NLP 모듈·검색 검증](nlp/README.md)
- [통합 의존성](docs/PORTAL_DEPENDENCIES.md)

첫 준비는 `python scripts/init_portal.py`, 이후 `docker compose up --build`입니다. 실제 Google 로그인에는 팀의 웹 OAuth 클라이언트와 허용 도메인 설정이 필요합니다.

이 연결은 물어보기·문서·관련 지식관리/승인 범위입니다. 과정·할 일·Android 앱을 포함한 전체 포털 완성이나 운영 Mac 검증을 뜻하지 않습니다.
