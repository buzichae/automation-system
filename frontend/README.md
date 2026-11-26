# 웹 프론트엔드

교육 과정 운영 포털의 웹 화면이다. 과정을 등록하면 할 일이 마감일과 함께 자동으로 생기고, 담당자가 처리하면 리더가 확인한다. 반응형(데스크톱 시안 기준, 모바일은 임시 배치)과 라이트·다크 모드를 지원한다.

- 담당 범위: 웹 프론트엔드 (로그인·승인 대기, 담당자·리더·관리자 화면, 챗봇)
- 백엔드는 Spring(`/api`), 챗봇 답변은 Spring을 거쳐 NLP 서비스가 만든다. API 목록은 [Spring API](../docs/SPRING_API.md)를 따른다.

## 사용자 가이드

화면을 쓰는 사람을 위한 설명서다. 개발을 몰라도 읽을 수 있게 썼고, 스크린샷이 들어 있다.

| 나는 | 읽을 문서 |
|---|---|
| 처음 써 본다 (로그인, 화면 구성, 용어) | [시작하기](user-guide/README.md) |
| 담당자: 내 할 일을 처리한다 | [담당자 설명서](user-guide/assignee.md) |
| 리더: 담당자가 끝낸 일을 확인한다 | [리더 설명서](user-guide/leader.md) |
| 관리자: 과정·템플릿·사용자를 관리한다 | [관리자 설명서](user-guide/admin.md) |

**담당자 홈**: 급한 일 수를 카드로 보고, 마감이 빠른 순서로 할 일을 처리한다.

![담당자 홈](user-guide/images/03-home.jpg)

**리더 홈**: 과정별 진행률을 보고, 담당자가 끝낸 일을 한 번에 여러 개 확인한다.

![리더 홈](user-guide/images/10-leader-home.jpg)

**챗봇**: 등록된 질문·답과 문서 안에서만 답하고, 근거 문서와 쪽수를 함께 보여 준다.

<img src="user-guide/images/09-chat-answer.png" alt="챗봇 답" width="360">

스크린샷은 목 모드의 예시 데이터로 찍었다(실제 사람·업무 정보 없음). 화면이 바뀌면 [목 모드](#1-목-모드-백엔드-없이)에서 같은 이름으로 다시 찍어 `user-guide/images/`에 덮어쓴다.

## 기술 스택

| 구분 | 사용 |
|---|---|
| 화면 | React 19 · TypeScript 7 · Vite 8 |
| 스타일 | Tailwind CSS 4 (설정은 CSS, `src/styles/tokens.css`) · shadcn/ui · Pretendard |
| 서버 데이터 | TanStack Query 5 |
| 화면 상태 | Zustand 5 (테마, 고른 사업) |
| 라우팅 | React Router 8 |
| HTTP | `fetch` 래퍼 (`src/lib/api/client.ts`) |
| 개발용 목 서버 | MSW 3 |
| 린트 | oxlint |

의존성은 정확한 버전으로 설치한다(`.npmrc`의 `save-exact=true`).

## 실행

Node.js 22 (CI·Docker 빌드와 같은 버전). `frontend` 폴더에서:

```powershell
npm ci
```

### 1. 목 모드 (백엔드 없이)

MSW가 브라우저 안에서 API 명세대로 응답한다. 화면 작업과 흐름 확인에 쓴다.

```powershell
copy .env.example .env.local   # VITE_USE_MOCK=true 로 바꾼다
npm run dev                    # http://localhost:3000/portal/login
```

- 예시 계정(관리자·리더·담당자·승인 대기)은 `src/mocks/data/db.ts`, 로그인 처리는 `src/mocks/handlers/auth.ts`에 있다. 실제 계정이 아닌 목 데이터다.
- 목 데이터는 새로고침하면 처음 상태로 돌아간다(로그인 상태만 탭을 닫을 때까지 유지).

### 2. 도커 백엔드에 연결

저장소 루트의 통합 서비스(Spring·NLP·PostgreSQL)를 먼저 띄운다. 방법은 [루트 README의 Spring 통합 서비스 실행](../README.md#spring-통합-서비스-실행)을 따른다. 기본 주소는 `http://127.0.0.1:3080/portal`이다.

`.env.local`을 이렇게 두고 개발 서버를 켜면, 화면은 개발 서버에서 바로 고치면서 API는 도커로 넘어간다.

```ini
VITE_BASE_PATH=/portal
VITE_PROXY_TARGET=http://127.0.0.1:3080
VITE_USE_MOCK=false
```

```powershell
npm run dev   # http://localhost:3000/portal/login
```

- 로그인 계정과 비밀번호는 루트 `.env`의 시험용 값을 쓴다. 비밀번호는 저장소에 올리지 않는다.
- 3000번을 이미 쓰고 있으면 `npm run dev -- --port 3001`처럼 다른 포트로 켠다.

### 3. 배포용 빌드

```powershell
npm run build     # tsc -b && vite build → dist/
npm run preview   # 빌드 결과 미리 보기
```

배포는 `infra/Dockerfile.frontend-proxy`가 `BASE_PATH`(기본 `/portal`)로 빌드한 뒤 Nginx가 정적 파일과 `/api` 프록시를 맡는다. 알 수 없는 경로는 `index.html`로 보낸다(SPA).

## 설정

환경변수는 `src/config/env.ts` 한 곳에서만 읽는다. 값은 `.env.local`에 두며 Git에 올리지 않는다(`.env.example`만 올린다).

| 이름 | 기본 | 설명 |
|---|---|---|
| `VITE_BASE_PATH` | (빈 값) | 앱이 붙는 경로. 백엔드 `BASE_PATH`와 같게 (예: `/portal`) |
| `VITE_PROXY_TARGET` | `http://localhost:8080` | 개발 서버가 `{BASE_PATH}/api`를 넘길 백엔드 주소. 개발 서버에서만 쓴다 |
| `VITE_USE_MOCK` | `false` | `true`면 MSW 목 서버를 켠다. 개발 중에만 |

`VITE_`로 시작하는 값은 빌드 결과(브라우저)에 그대로 들어간다. 토큰·비밀번호를 넣지 않는다.

## 폴더 구조

```
src/
  main.tsx · index.css      진입점, Tailwind, 다크 모드
  styles/                   색·글자 스타일 토큰, 글꼴
  app/                      라우터, 경로 상수(paths.ts), 권한 가드, 공통 레이아웃
  features/                 기능별 폴더
    auth tasks courses ask documents leader
    admin/                  courses templates imports users master documents ask system api-clients
  components/ui/            shadcn 원본
  components/common/        여러 기능이 같이 쓰는 조각 (표, 상태 표시, 패널 등)
  lib/                      API 클라이언트·오류, 쿼리 설정, 날짜, 주소 상태
  stores/                   Zustand (테마, 현재 사업)
  hooks/ · types/ · config/ · mocks/
```

기능 폴더 안은 `api.ts`(호출) · `keys.ts`(쿼리 키) · `hooks.ts`(Query 훅) · `components/` · `pages/` · `index.ts`(밖에 공개할 것만)로 나눈다.

- 의존 방향은 `app → features → components, lib` 한쪽으로만. 다른 기능은 그 기능의 `index.ts`로만 가져온다.
- 공통 컴포넌트는 데이터를 직접 불러오지 않고 값과 콜백을 props로 받는다.
- 경로 별칭은 `@/` (예: `@/features/tasks`).

## 화면 동작 원칙

- **서버 데이터와 화면 상태를 나눈다.** 서버 데이터는 TanStack Query, 화면 상태만 Zustand. 로그인 사용자(`/api/me`)도 Query로 다룬다.
- **화면 상태는 주소에 둔다.** 필터·탭·검색·할 일 상세 패널(`?task=123`)·처리 기록 서랍(`?feed=open`)은 쿼리에 저장해 새로고침이나 링크 공유에도 같은 화면이 열린다.
- **권한은 서버가 판단한다.** 가드와 버튼 숨김은 화면 분기용이고, 버튼 표시는 서버가 준 `permissions`를 따른다.
- **오류는 `error.code`로 나눈다.** 401·세션 만료면 로그인 화면으로 보내고 안내 문구를 보인다.
- **날짜는 문자열 그대로** (`"2026-11-13"`) 다루고 시간대 변환을 하지 않는다. 시각은 KST.
- 모든 화면에 불러오는 중 · 빈 상태 · 오류(다시 시도)를 둔다. 입력에는 `label`을 연결하고 키보드 포커스가 보이게 한다.

## 확인

```powershell
npm run lint                         # oxlint
npx tsc -b                           # 타입 검사
npm run build                        # 타입 검사 + 빌드
```

- CI(`.github/workflows/ci.yml`)가 PR마다 `npm ci` → 린트 → 빌드 → `npm audit --audit-level=high`를 돌린다.
- E2E·단위 테스트는 아직 없다(`e2e/`는 빈 폴더). 화면은 목 모드와 도커 연결 환경에서 브라우저로 확인한다.
- 할 일 1만 건 목록: 담당자 1명 10,178건(DB 전체 20,722건)에서 담당자 홈 목록 표시 중간값 0.62초, 최대 0.69초(5회, 개발 PC Chrome, 백엔드 대용량 예시 데이터). 서버가 100건씩 보내 건수와 상관없이 빠르다.

### 알려진 문제

- **Windows 한글 경로에서 빌드가 `0xC0000409`로 종료**: Node 24.12의 `fs.rmSync`가 한글이 든 경로를 지울 때 죽는 문제다(코드 문제 아님). 영문 경로로 옮기거나, `npx tsc -b && npx vite build --emptyOutDir=false`로 빌드한다(기존 `dist`를 지우지 않음).
- **모바일 시안 없음**: md(768px) 미만은 임시 배치다(메뉴 한 줄 가로 스크롤, 챗봇·처리 기록은 전체 화면). 시안이 오면 교체한다.
- **리더 홈 주별 기한 지남 추이**: API 응답(`overdueTrend`)은 받지만 시안에 자리가 없어 그리지 않는다.

## 기여 방식

- 브랜치는 `dev`에서 나누고 PR의 base는 `dev`다. PR에는 팀원 리뷰 기록이 있어야 한다.
- 새 라이브러리는 릴리스 후 2주가 지난 버전만, 버전을 명시해 설치하고 이유와 라이선스를 PR에 적는다.
- 업무 문구(사업·영역·조직 단위 이름, 템플릿 항목명)는 코드에 넣지 않고 서버 데이터로만 보여 준다.
