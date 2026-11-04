# 팀 포털 프런트엔드

React 19 / TypeScript / Vite 기반의 실제 포털 화면입니다. 기존 의존성과 package-lock.json을 유지합니다.

- 경로: /login, /ask, /documents, /admin/knowledge, /admin/users
- 같은 출처 백엔드가 /api/session과 /api/nlp/* 프록시, 인증 API, 빌드된 dist를 제공합니다. Google 설정이 없으면 로그인이 명시적으로 차단됩니다.
- 개발 계정 선택은 서버 auth_mode가 development일 때만 나타납니다. 합성 프로필은 서버에서 받습니다.
- 모든 POST/PATCH는 세션 응답의 CSRF 토큰을 X-CSRF-Token에 전달합니다. 토큰은 메모리에만 보관하며 표시하거나 저장하지 않습니다.
- 권한 변경, 사업 변경, 로그아웃은 이전 클라이언트 요청과 결과/PDF를 취소 및 초기화합니다. 서버에 이미 접수된 저장 작업은 계속될 수 있으며 취소 완료로 표시하지 않습니다. 세션은 포커스 시점과 20초 주기로 재확인합니다. 실제 권한 검사는 서버 책임입니다.
- 관리자 변경은 202 접수 후 작업 상태가 done일 때만 완료로 표시합니다. 통신 실패 시 작업 ID로 다시 확인할 수 있습니다. 원래 NLP API에 없는 삭제는 만들지 않고 활성 해제를 제공합니다.
- PDF만 iframe으로 열며 NLP HTML 앱을 포함하지 않습니다. PDF URL은 문서 ID와 현재 사업으로 직접 조립합니다.

## 실행

Node와 기존 잠금 의존성이 준비된 환경에서 npm ci, npm run lint, npm run build. 운영에서는 백엔드가 frontend/dist를 같은 출처로 제공해야 합니다. 개발용 npm run dev는 /api, /auth를 PORTAL_DEV_BACKEND 또는 http://localhost:8080으로 프록시합니다. Vite preview 단독 실행은 인증 백엔드를 제공하지 않습니다.

## 범위 및 검증

질문 검색, 자료실, 기존 NLP 지식 편집/질문함/업로드/설정, 사용자 승인만 구현합니다. 과정/업무 관리 데이터나 외부 화면은 만들지 않습니다. 실제 Google 로그인에는 승인된 웹 OAuth 설정이 필요합니다. 본 UI 구현만으로 실제 Google 인증, 모델 정확도, 서버 권한 검사가 검증된 것은 아닙니다.

Vite 프록시 개발 시 PORTAL_PUBLIC_ORIGIN은 브라우저가 접속하는 Vite 출처와 일치해야 합니다. 익명 개발 로그인도 CSRF 보호를 사용하므로 /api/session의 익명 응답에 토큰이 필요합니다.
