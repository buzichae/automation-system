# 포털 연결 의존성

프론트엔드는 기존 package.json/package-lock.json을 유지했습니다. 새 백엔드는 다음 목적으로 라이브러리를 사용합니다.

- FastAPI: 인증/API/정적 화면 연결, MIT
- uvicorn: ASGI 서버 실행, BSD-3-Clause
- SQLAlchemy: 사용자·세션·승인 저장, MIT
- psycopg 및 psycopg-binary: PostgreSQL 연결, LGPL-3.0-only
- google-auth: Google ID 토큰의 공식 서명/클레임 검증, Apache-2.0
- requests: Google 인증 라이브러리의 인증서 요청, Apache-2.0
- httpx: OAuth 코드 교환과 내부 NLP HTTP 연결, BSD-3-Clause

전이 의존성30개의 버전·배포물 해시·라이선스는 portal-backend-dependencies.json에 있습니다. Windows용 준비 파일은 PyPI SHA256과 대조했습니다. requirements.lock.txt는 정확한 버전 목록이며 Windows wheel 해시를 Mac에 그대로 적용하지 않습니다. 다른 OS의 네이티브 wheel 및 전체 Docker 빌드는 별도 검증합니다.

NLP 모델/라이브러리의 기존 목록은 nlp/LICENSES.md를 보세요. 모델 가중치와 설치 패키지 파일은 Git에 넣지 않습니다. LGPL 등 의존성의 고지·재배포 의무는 배포 시 유지해야 합니다.
