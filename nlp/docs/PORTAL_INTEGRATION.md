# 팀 포털 연결 계약

## 담당 경계

이 모듈은 질문 분류, 등록 답변, PDF 구절 검색, 지식 관리와 관련 기록을 제공합니다. NLP 자체는 로그인·승인·역할을 결정하지 않습니다. 루트의 frontend/와 backend/에 React 포털 및 Google 인증·승인용 연결 백엔드가 추가되었으며, 실행과 설정은 [통합 실행법](../../docs/PORTAL_SETUP.md)을 참고합니다. 과정·할 일 API 전체를 구현한 것은 아닙니다.

브라우저는 팀 포털의 같은 출처 API를 호출하고, **인증된 팀 백엔드가** 이 NLP 모듈을 호출합니다. NLP 서비스 토큰을 프론트엔드 환경변수나 JS에 넣지 않습니다.

## 인증 모드

- `--demo`: 가상 데이터 기능 시연. 서버에 정의된 테스트 계정을 선택하며 HttpOnly·SameSite 쿠키를 발급합니다. 실제 Google 로그인이라고 주장하지 않습니다.
- 운영 기본 `portal`: `NLP_SERVICE_TOKEN`이 없으면 시작하지 않습니다. 모든 사용자 API는 서버 간 Bearer 인증과 사용자 문맥이 필요합니다. 시연 로그인 API는 사용할 수 없습니다.

팀 백엔드가 전달할 헤더:

```text
Authorization: Bearer ${NLP_SERVICE_TOKEN}
X-Portal-Context: ${BASE64URL_UTF8_JSON}
```

문맥 JSON의 예:

```json
{"id":"opaque-user-id","name":"사용자 표시명","role":"member","businesses":[{"id":1,"name":"사업 1"}],"allowed_doc_ids":["doc-1"],"allowed_intent_keys":["annual_leave"]}
```

문맥은 브라우저 Body에서 그대로 복사하면 안 됩니다. 승인된 로그인 세션과 서버의 권한 DB에서 구성합니다. id는 가급적 이메일 대신 불투명 식별자를 사용합니다. role은 member/leader/admin입니다. allowlist를 생략하면 해당 사업 안에서 제한하지 않고, 빈 목록이면 전부 거절합니다.

`business` 요청값은 문맥의 허용 사업 중 하나여야 합니다. 질문 종류와 등록 답변, 근거 문서를 각각 검사합니다. 사용자 선택은 권한 증명이 아닙니다.

### 사업 ID와 이름 변경

Spring의 `businesses`는 `{id,name}` 객체 목록입니다. 사업 ID는 양의 64비트 정수이며 한 문맥에서 ID와 이름이 각각 유일해야 합니다. 이름은 앞뒤 공백 없는 1~100자 문자열이고 `;`와 제어문자를 포함할 수 없습니다. 최대 128개이며 빈 목록은 사업 접근을 허용하지 않습니다. 문자열·객체 혼합, 잘못된 ID, 중복 ID·이름은 `401 invalid_context`로 거절합니다.

최초 요청에서 SQLite의 `portal_businesses` 테이블에 ID와 기존 지식의 사업 저장 키를 연결합니다. 같은 이름의 기존 문서·QA·질문 기록을 그대로 사용하며, 원본 CSV·PDF와 지식 스냅샷은 다시 쓰지 않습니다. 이후 같은 ID의 이름이 바뀌면 같은 저장 키를 사용하고 응답의 `business`·`businesses`에는 요청 문맥의 현재 이름을 표시합니다. 관리자 등록과 PDF 업로드의 사업 이름도 이 저장 키로 변환합니다. 이 연결은 재시작과 SQLite 백업·복구 후에도 유지됩니다.

브라우저의 `business` 필드는 기존처럼 **현재 사업 이름 문자열**을 사용합니다. 문서 조회·질문·관리자 등록에서 이름을 선택하고, ID 객체는 신뢰할 수 있는 백엔드의 문맥 헤더에만 보냅니다. `/api/me`의 사업 목록도 이름 문자열 목록을 유지합니다.

기존 `businesses:["사업 1"]` 문맥도 지원합니다. ID 연결이 없는 이름은 기존처럼 처리하고, 이미 연결된 현재 이름은 같은 저장 키로 해석합니다. 이름이 바뀐 뒤의 과거 이름, 다른 ID가 이미 소유한 이름, 다른 기존 지식 범위와 겹치는 이름 변경은 `409 business_context_conflict`로 거절합니다. 다른 사업에 기존 자료를 자동으로 넘기지 않기 위해 과거 이름도 예약합니다. 이름 재사용이나 자료 이관은 명시적으로 검토해야 하며, 자동으로 연결을 덮어쓰지 않습니다.

최초 ID 연결 **전에** 이미 이름이 바뀌었다면 현재 이름만으로 과거 지식의 사업을 추측할 수 없습니다. 최초 연결 시 사업 이름과 기존 지식 범위를 확인해야 합니다. 기존 이름으로 연결을 확보한 뒤 같은 ID로 변경 이름을 전달하거나 별도 데이터 이관을 진행합니다.

`portal_businesses`는 서버 시작 시 기존 SQLite에도 자동으로 추가됩니다. 잘못된 토큰·역할·allowlist는 사업 ID 연결을 저장하기 전에 거절하고, 한 요청의 사업 연결은 전체 성공 또는 전체 롤백으로 처리합니다.

## 기본 API

- `POST /api/ask`: `{question,business,mode:"auto"|"documents"}`. 답변/후보/자료 없음/개인정보 경고/화면 경로 결과와 `log_id`.
- `POST /api/ask/{id}/select`: `{intent_key,qa_key?}`. 본인 기록의 이전에 제시된 선택만 허용합니다.
- `POST /api/ask/{id}/no-answer`: 본인 질문의 불만족 표시.
- `GET /api/documents?business=...`: 허용된 문서 메타데이터.
- `GET /api/documents/{id}/file?business=...`: 인증된 PDF. Range 및 사이트 안 iframe 열람.
- `GET /api/documents/{id}/pages/{page}?business=...`: 해당 쪽의 실제 추출 텍스트.
- `GET /api/admin/knowledge`, `/questions`: 관리자 지식 및 미처리 질문.
- `POST /api/admin/intents`, `/examples`, `/qa`, `/documents`: 관리자 등록/수정. PDF는 multipart, 나머지는 JSON.
- `PATCH /api/admin/settings`: 기준값 변경.
- `GET /api/admin/jobs/{id}`: 등록 반영 상태. done 뒤 새 지식을 사용합니다.
- `POST /api/admin/questions/{id}/resolve`: 처리 표시.

새 QA는 question,answer,business,source_doc_id,source_page를 갖습니다. 기존 분류는 intent_keys로 연결하고, 새 분류와 함께 만들 때는 new_intent_name을 지정할 수 있습니다. add_example 기본값은 true입니다.

## 원자적 변경과 저장

관리 변경은 새 스냅샷을 검증하고 같은 모델로 색인을 준비한 후, revision 비교 DB 커밋과 서비스 교체를 합니다. 실패하면 기존 지식이 유지됩니다. 원본 CSV와 평가 질문은 바꾸지 않습니다.

별도 SQLite 상태 DB와 업로드 PDF가 data-dir에 남습니다. 팀 PostgreSQL 설정이나 마이그레이션 파일은 덮어쓰지 않았습니다. 팀이 PostgreSQL을 지식의 단일 원본으로 정하면 snapshot/commit 저장 어댑터를 합의해야 하며, 두 관리자에서 같은 지식을 별도로 고치면 안 됩니다.

## 배포

모듈용 `Dockerfile.service`, `compose.portal.yaml`과 `run_docker.sh`를 제공합니다. 시연 Compose는 host 127.0.0.1에만 포트를 공개합니다. 컨테이너 내부 바인딩은 0.0.0.0이며, 외부 공개 배포를 뜻하지 않습니다.

운영에서는 시연 플래그를 제거하고 토큰을 환경변수/비밀 저장소로 주입합니다. NLP 포트는 내부 네트워크에만 두고, 팀 백엔드의 인증 프록시를 통해 요청합니다. 컨테이너 이름을 Host로 쓰면 `NLP_ALLOWED_HOSTS`에 명시합니다. CORS 전체 허용으로 해결하지 않습니다.

실제 포털의 할 일 화면 경로가 확정되면 settings.screen_routes에 내부 경로를 설정합니다. 설정 전에는 이동 가능하다고 표시하지 않습니다.

## 검증의 한계

Windows 개발 환경의 검증과 운영 Apple Silicon Mac 성능은 별개입니다. 전체 팀 서비스 Compose, 실제 Google 로그인, Mac 1초 응답 조건은 해당 환경에서 별도 통합 검증이 필요합니다. 이전 분류 Top-3 성적을 전체 서비스 답변 정확도로 표현하지 않습니다.
