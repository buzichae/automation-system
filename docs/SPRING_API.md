# Spring 백엔드 API

Spring 백엔드(`backend/`)가 제공하는 API 정리본입니다. 팀이 운영 측 요구사항 명세서와 질의응답을 바탕으로 설계한 API 명세서(v4)대로 만들었고, 구현하면서 추가하거나 바뀐 부분은 [명세서와 다른 점](#명세서와-다른-점)에 모았습니다. 이 문서가 지금 코드 기준의 최종 API 문서입니다.
실행·환경변수는 [SPRING_BACKEND.md](SPRING_BACKEND.md), 의존성 라이선스는 [SPRING_DEPENDENCIES.md](SPRING_DEPENDENCIES.md)를 봅니다.

## 공통 규칙

### 주소
- 모든 경로 앞에 `BASE_PATH`(기본 `/portal`)가 붙습니다. 예: `POST /portal/api/auth/login`
- 이 문서의 경로는 `BASE_PATH`를 뺀 값입니다.

### 인증
| 대상 | 방식 | 경로 |
|---|---|---|
| 사람 | 서버 세션 + 세션 쿠키 (`spring-session-jdbc`, DB 저장) | `/api/**` (연동 API 제외) |
| 다른 시스템 | `Authorization: Bearer <서비스 토큰>` | `/api/integration/**` 만 |

- 사람 세션으로 연동 API를 부르거나, 서비스 토큰으로 일반 API를 부르면 401입니다.
- 세션 만료: 마지막 사용 뒤 4시간(`SESSION_TIMEOUT`), 로그인 뒤 최대 12시간(`SESSION_MAX_AGE`). 만료되면 401 `UNAUTHENTICATED`.
- **CSRF**: 서버가 `XSRF-TOKEN` 쿠키를 내려주고, 상태를 바꾸는 요청(POST·PATCH·PUT·DELETE)은 `X-XSRF-TOKEN` 헤더에 그 값을 넣어야 합니다. 연동 API는 제외.
- 계정 상태: 처음 보는 이메일로 로그인하면 승인 대기(`PENDING`) 계정이 생깁니다. 승인 대기는 `GET /api/me`와 로그아웃만 되고 나머지는 403 `ACCOUNT_PENDING`. 비활성(`INACTIVE`)은 다음 요청부터 막힙니다.

### 역할
| 역할 | 설명 |
|---|---|
| 담당자 `ASSIGNEE` | 배정된 과정의 자기 영역 할 일을 처리 |
| 리더 `LEADER` | 범위(`ORG_UNIT` 조직 단위 / `AREA` 영역) 안의 할 일을 보고 확인. 한 사람이 여러 범위를 가질 수 있음(합집합) |
| 관리자 `ADMIN` | 전체 (`ALL`) |

리더가 볼 수 있는 범위:

| 할 일 (리더 소속: 조직 단위 1) | 조직 단위 리더 (조직 단위 1) | 영역 리더 (영역 2) |
|---|---|---|
| 조직 단위 1의 영역 2 | 보기·확인 | 보기·확인 |
| 조직 단위 1의 다른 영역 | 보기·확인 | 보기만 |
| 조직 단위 2의 영역 2 | 안 보임 | 보기·확인 |
| 조직 단위 2의 다른 영역 | 안 보임 | 안 보임 |
| 폐쇄된(전체 공개) 조직 | 보기·확인 | 보기·확인 |

담당자는 맡은 과정 안에서 자기 영역 할 일을 보기·처리하고, 자기 영역이 「다른 영역 열람 허용」이면 다른 영역 할 일을 보기만 합니다.

### 요청·응답 형식
- JSON, 필드 이름은 camelCase. 날짜는 `YYYY-MM-DD`, 시각은 KST(`+09:00`) ISO 8601.
- 목록 응답: `{ "items": [...], "page": 1, "size": 20, "total": 123 }` (페이지가 없는 목록은 `{ "items": [...] }`)
- 페이지는 1부터, `size`는 1~100.
- 서버가 받는 날짜 범위는 2000-01-01 ~ 2100-12-31 입니다(등록·변경할 때). 조회 필터는 막지 않습니다.

### 오류 응답
```json
{ "error": { "code": "TASK_ALREADY_DONE", "message": "이미 완료된 할 일입니다.", "fields": [] } }
```
- `fields`는 입력값 오류(400 `VALIDATION_FAILED`)일 때 `[{ "field": "reason", "message": "거절 사유를 입력해 주세요." }]` 형식으로 옵니다.
- 물어보기·문서 API는 NLP 응답을 그대로 넘기므로 NLP 오류 형식을 따릅니다.
- 처리 API의 판정 순서: 404·403(볼 수 없음) → 409 상시 업무 → 409 상태 → 403 권한.

| 코드 | HTTP | 뜻 |
|---|---|---|
| `VALIDATION_FAILED` | 400 | 입력값 오류 |
| `UNAUTHENTICATED` | 401 | 로그인 필요 (세션 없음·만료) |
| `INVALID_TOKEN` | 401 | 연동 API 토큰 없음·틀림·폐기 |
| `ACCOUNT_PENDING` | 403 | 승인 대기 계정 |
| `FORBIDDEN` | 403 | 역할 권한 없음 |
| `OUT_OF_SCOPE` | 403 | 담당 범위 밖 |
| `NOT_FOUND` | 404 | 없는 경로·대상 |
| `INTERNAL_ERROR` | 500 | 서버 오류 (내부 정보는 응답에 넣지 않음) |

기능별 오류 코드는 각 API 설명에 적었습니다.

### 할 일 상태 (`status`, 서버 계산값)
| 값 | 뜻 |
|---|---|
| `OVERDUE` | 마감 지남 (미완료) |
| `DUE_SOON` | 마감 임박 (설정의 임박 기준 영업일 안, 기본 3영업일) |
| `DUE_WEEK` | 7일 안 마감 |
| `PLANNED` | 그 뒤 마감 |
| `AWAITING_REVIEW` | 완료했고 리더 확인이 필요한데 아직 확인 전 (`isDone`은 true) |
| `DONE` | 완료 (확인이 필요 없거나 확인됨) |
| `ALWAYS` | 상시 업무 (마감 없음, 메모만 가능) |

마감일(`dueDate`)은 `기준일 + 오프셋`(`rawDate`)이 토·일·공휴일·회사 휴무일이면 앞의 영업일로 당긴 날이고, 당긴 이유는 `shiftReason`(공휴일 이름, 「토요일」, 「일요일」, 안 당겼으면 null)에 옵니다.

---

## 1. 로그인 (`auth/`)

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| POST | `/api/auth/login` | 누구나 | 시험용 로그인. `{email, password}` → `{user}`, 세션 쿠키 발급 |
| POST | `/api/auth/logout` | 로그인 | 세션 종료. 204 |
| GET | `/api/me` | 로그인 (승인 대기 포함) | 내 정보 `{user}` |

- `user`: `{id, email, name, status, orgUnit, areas, roles: [{role, scopeType, scopeValue}]}`
- 시험용 로그인은 `AUTH_MODE=test`일 때만 켜지고 비밀번호는 공통 값(`TEST_LOGIN_PASSWORD`)입니다. 꺼져 있으면 403 `FORBIDDEN`.
- 처음 보는 이메일이면 승인 대기 계정을 만들고 200(이름은 이메일 @ 앞부분으로 임시 지정).
- 오류: 401 `INVALID_CREDENTIALS`, 403 `DOMAIN_NOT_ALLOWED`(허용 도메인 밖), 403 `ACCOUNT_INACTIVE`.

## 2. 할 일 (`task/`)

### 조회
| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/tasks/my` | 로그인 | 내 할 일 목록 |
| GET | `/api/tasks` | 리더·관리자 | 범위 안 할 일 목록 |
| GET | `/api/tasks/{id}` | 볼 수 있는 사람 | 할 일 상세 |

- 공통 쿼리: `business`, `status`, `courseId`, `stage`, `from`·`to`(마감일), `done`, `q`(검색어), `page`, `size`, `sort`(기본 `dueDate,asc`).
- `/my`: `date`(상태 계산 기준일, 기본 오늘), `scope=area`(기본, 내가 담당인 할 일) 또는 `all`(맡은 과정의 모든 영역, 내 영역이 다른 영역 열람 허용일 때만 넓어짐). 폐쇄된 조직 과정은 리더·관리자 역할이 없으면 빠집니다.
- `/api/tasks`: `scope=leader`(리더로서 볼 수 있는 할 일 전체) 필수. 관리자는 scope와 상관없이 전체, 리더의 `scope=all`은 403.
- 목록 항목: `{id, courseId, courseKey, courseName, templateKey, name, stage, area, tags, cycleNo, baseDate, offsetDays, rawDate, dueDate, shiftReason, status, reviewRequired, isDone, isConfirmed, needsAttention, canConfirm, canResolveAttention, assignees, owner}`
- 상세는 목록 항목에 `performer`, `system`, `linkedDocument {id, title}`, `logs`(처리 기록), `permissions`(버튼 표시 여부)를 더합니다.
- `permissions`: `canComplete`, `canCancel`, `canConfirm`, `canCancelReview`, `canMemo`, `canClaim`, `canReleaseClaim`, `canAssignOwner`, `canResolveAttention`
- 상태 필터·정렬은 서버에서 계산한 상태 기준이고, 이름 정렬은 가나다순, 상시 업무는 항상 맨 뒤입니다.

### 처리
모든 처리 API는 성공하면 할 일 상세를 돌려주고, 처리 기록(`completion_log`, 지우거나 고치지 않음)과 감사 로그를 같은 트랜잭션에서 남깁니다.

| 메서드 | 경로 | 할 수 있는 사람 | 설명 |
|---|---|---|---|
| POST | `/api/tasks/{id}/complete` | 이 할 일의 담당자, 확인 범위의 리더·관리자 | 완료. 본문 `{memo}` 선택. 리더·관리자가 하면 「대신 완료」(`onBehalfOf` 기록) |
| POST | `/api/tasks/{id}/cancel` | 처리한 사람보다 한 단계 위 역할 | 완료 취소. 담당자의 완료 → 확인 범위 리더·관리자, 리더가 확인했거나 대신 한 완료 → 관리자 |
| POST | `/api/tasks/{id}/review` | 확인 범위의 리더·관리자 | 리더 확인 |
| POST | `/api/tasks/review` | 리더·관리자 | 리더 확인 일괄. `{taskIds}` → `{succeeded: [id], failed: [{id, code}]}` (건마다 따로 처리) |
| POST | `/api/tasks/{id}/review/cancel` | 관리자 | 리더 확인 취소 |
| POST | `/api/tasks/{id}/memo` | 이 할 일의 담당자, 확인 범위의 리더·관리자 | 상시 업무 메모. `{memo}` 필수 |
| POST | `/api/tasks/{id}/attention/resolve` | 확인 범위의 리더·관리자 | 「확인 필요」 해결 표시. `{memo}` 선택 |
| POST | `/api/tasks/{id}/claim` | 그 과정 담당자 | 공통 업무(영역 없는 할 일) 「내가 맡기」 |
| POST | `/api/tasks/{id}/claim/cancel` | 맡은 본인, 확인 범위의 리더·관리자 | 맡기 취소 |
| PUT | `/api/tasks/{id}/owner` | 확인 범위의 리더·관리자 | 공통 업무 맡을 사람 지정. `{email}` (null이면 비움) |

- 같은 할 일을 동시에 완료하면 하나만 성공하고 나머지는 409 `TASK_ALREADY_DONE`.
- 완료 취소 뒤에는 미완료로 돌아가고, 리더 확인·확인 필요가 풀리며, 마감은 지금 일정으로 다시 계산합니다.
- 다른 영역 할 일을 보기만 하는 사람은 완료·메모할 수 없습니다.
- 오류(409): `TASK_ALREADY_DONE`, `TASK_NOT_DONE`, `TASK_ALWAYS_OPEN`(상시 업무 완료·취소·확인), `TASK_NOT_CONFIRMABLE`, `TASK_NOT_CONFIRMED`, `TASK_NOT_ALWAYS`(상시 업무가 아닌데 메모), `TASK_NOT_NEEDS_ATTENTION`, `TASK_NOT_COMMON`(영역 있는 할 일 맡기), `TASK_ALREADY_CLAIMED`. 422 `OWNER_NOT_ASSIGNEE`(그 과정 담당자가 아닌 사람 지정).

### 홈
| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/home/assignee` | 로그인 | 담당자 홈 |
| GET | `/api/home/leader` | 리더·관리자 | 리더 홈 |
| GET | `/api/home/leader/feed` | 리더·관리자 | 리더 홈 처리 기록 (페이지, 기본 12건) |

- 모두 `business`(사업 이름) 선택 쿼리를 받습니다.
- 담당자 홈: `{asOf, counts {overdue, dueSoon, awaitingReview, courses}, month {due, done}, past {due, done}, nextTask, week: [{date, count, hasOverdue, nonWorkingReason}]}`. 대상은 `/my` 기본 범위. `counts.courses`는 끝나지 않은 담당 과정 수, `nextTask`는 오늘 이후 마감인 미완료 중 가장 빠른 것.
- 리더 홈: `{scopes, publicOrgUnits, awaitingReview, overdueTrend: [{weekStart, weekEnd, count}], courseProgress: [{courseId, name, progress}], feed}`. 대상은 `/api/tasks?scope=leader`와 같은 범위(관리자는 전체). `awaitingReview`는 확인 대기 건수(보기만 하는 건 포함), `overdueTrend`는 이번 주 포함 6주, `courseProgress`는 끝나지 않은 과정의 진행률(마감 지난 할 일 중 완료 비율).

## 3. 과정 (`course/`)

### 조회 (역할별 범위)
| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/courses` | 로그인 | 볼 수 있는 과정 목록. `business`, `status`(`UPCOMING`·`ONGOING`·`ENDED`), `orgUnit`, `q`, 페이지, `sort`(기본 `startDate,desc`) |
| GET | `/api/courses/{id}` | 볼 수 있는 사람 | 과정 상세 |
| GET | `/api/courses/{id}/tasks` | 볼 수 있는 사람 | 과정별 할 일. `stage`, `status`, 페이지(기본 100건), `sort` |
| GET | `/api/courses/{id}/changes` | 볼 수 있는 사람 | 일정 변경 이력 `[{id, at, actor, changes: [{field, before, after}], recalculatedTasks, keptDoneTasks}]` |

- 볼 수 있는 과정: 관리자 전체, 리더는 폐쇄된 조직 + 자기 조직 + 자기 영역 할 일이 있는 과정, 담당자는 배정된 과정(폐쇄된 조직 제외). 못 보면 403 `OUT_OF_SCOPE`, 보관·없음은 404.
- 과정 항목: `{id, externalKey, business, name, startDate, endDate, capacity, lengthType, orgUnit, status, progress, assignees: {영역 code: [{email, name, exists}]}, warnings}`
- `lengthType`: 시작~종료 양 끝 포함 180일 이상이면 `LONG`, 아니면 `SHORT` (서버 계산).
- `warnings`: `UNASSIGNED_AREA`(그 영역 할 일이 있는데 담당자 없음), `INACTIVE_USER`(비활성 담당자).

### 관리
| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/admin/courses` | 관리자 | 관리용 목록. `warning=true`(경고 있는 과정만), `archived=true`(보관 목록) 추가 |
| POST | `/api/admin/courses` | 관리자 | 과정 등록 → 템플릿대로 할 일 생성. `{externalKey, business, name, startDate, endDate, capacity, orgUnit, assignees}` → `{course, createdTasks}` |
| PATCH | `/api/admin/courses/{id}` | 일정: 관리자 / 배정: 관리자·리더(범위 안) | 일정(`startDate`·`endDate`)이나 담당 배정(`assignees`) 변경 → `{course, recalculatedCount, keptDoneCount, needsAttentionCount}` |
| POST | `/api/admin/courses/{id}/reschedule-preview` | 관리자 | 일정 변경 미리보기 (저장 안 함) |
| DELETE | `/api/admin/courses/{id}` | 관리자 | 처리 기록이 있으면 보관(`ARCHIVED`), 없으면 실제 삭제(`DELETED`) → `{id, result}` |
| POST | `/api/admin/courses/{id}/restore` | 관리자 | 보관 과정 복원 (할 일은 다시 계산하지 않음) |

- 일정을 바꾸면 미완료 할 일의 마감을 다시 계산하고, 완료 할 일은 그대로 두되 월 주기 기간이 달라지거나 없어지면 「확인 필요」(`needsAttention`)로 표시합니다.
- 리더의 배정 변경 범위: 조직 단위 리더는 자기 조직 과정의 전체 영역, 영역 리더는 모든 조직 과정의 자기 영역만, 폐쇄된 조직 과정은 관리자만.
- 보관된 과정은 모든 목록·상세·처리에서 빠지고(404) 보관 목록에만 나옵니다.
- 오류: 409 `EXTERNAL_KEY_DUPLICATE`, 409 `EXTERNAL_KEY_ARCHIVED`(보관된 과정의 외부 키), 409 `COURSE_NOT_ARCHIVED`.

### 과정 CSV 가져오기
| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/admin/courses/import/template.csv` | 관리자 | 양식 파일 |
| POST | `/api/admin/courses/import?dryRun=true` | 관리자 | 미리보기 (multipart `file`, 5MB) → `{jobId, summary {add, change, same, missing, error}, rows}` |
| POST | `/api/admin/imports/{jobId}/apply` | 관리자 | 미리보기한 작업 적용 → `{added, changed, recalculatedTasks}` |
| GET | `/api/admin/imports` | 관리자 | 가져오기 이력 (과정 CSV·설정 가져오기 공통) |

- `dryRun=true`(미리보기)만 받고, 적용은 반드시 `apply`로 합니다. 오류 줄이 있으면 적용할 수 없습니다(422 `IMPORT_HAS_ERRORS`).
- 필수 열 7개: `external_key`, `business`, `name`, `start_date`, `end_date`, `capacity`, `org_unit`. 담당자는 `assignee_<영역 code>` 열(여러 명은 `;`).
- 줄 오류 예: `VALUE_REQUIRED`, `VALUE_TOO_LONG`, `EXTERNAL_KEY_DUPLICATED`, `UNKNOWN_ORG_UNIT`, `INVALID_EMAIL`, `BUSINESS_CHANGED`, `DATE_OUT_OF_RANGE`.
- 파일 형식은 내용으로 확인합니다(UTF-8 글자 파일만, 아니면 400 `UNSUPPORTED_FILE_TYPE`). 너무 크면 413 `FILE_TOO_LARGE`.

## 4. 템플릿 (`template/`)

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/admin/templates` | 관리자 | 템플릿 목록. `business` 선택 |
| POST | `/api/admin/templates` | 관리자 | 템플릿 항목 등록 → 끝나지 않은 과정에 할 일 생성 |
| PATCH | `/api/admin/templates/{id}` | 관리자 | 보낸 항목만 수정 → `{template, affected {recalculatedCount, needsAttentionCount}}` |
| POST | `/api/admin/templates/preview` | 관리자 | 오프셋 미리보기. `{baseDate, offsets, sampleDate}` → `{defaultDue, longDue, shortDue}` |

- 항목: `{id, templateKey, business, name, stage, area, tags, baseDate, offsets {defaultOffset, longOffset, shortOffset}, performer, system, documentId, needsReview, active}`
- `baseDate`: `START_DATE`, `END_DATE`, `MONTHLY_CYCLE_END`(월 주기), `ALWAYS`(상시 업무).
- 오프셋: 과정이 `LONG`이면 `longOffset`, `SHORT`면 `shortOffset`을 쓰고, 그 값이 없을 때만 `defaultOffset`을 씁니다.
- 수정하면 미완료 할 일의 마감을 다시 계산하고, 계산이 달라진 완료 할 일은 기록을 그대로 두고 「확인 필요」로 표시합니다.
- 잘못 만든 항목은 지우지 않고 `{"active": false}`로 끕니다(미완료 할 일은 무효 처리, 완료 할 일은 기록 유지).
- 오류: 409 `KEY_DUPLICATE`(같은 사업의 템플릿 키 중복).

## 5. 사용자 (`user/`)

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/admin/users` | 관리자, 조직 단위 리더(승인 대기만) | 사용자 목록. `status`, `q`, 페이지 |
| POST | `/api/admin/users` | 관리자 | 사용자 미리 등록 (바로 활성) |
| POST | `/api/admin/users/{id}/approve` | 관리자, 조직 단위 리더(자기 조직으로만) | 가입 승인 |
| POST | `/api/admin/users/{id}/reject` | 관리자, 조직 단위 리더 | 가입 거절 |
| PATCH | `/api/admin/users/{id}` | 관리자 | 이름·소속·영역·상태 수정 |
| PUT | `/api/admin/users/{id}/roles` | 관리자, 조직 단위 리더(자기 조직 소속에게만) | 역할 교체 |

- 승인: `{name, orgUnit, areas, roles: [{role, scopeType, scopeValue}]}` → `{user, linkedCourseCount}`. `name` 필수(50자 이하). 같은 이메일로 비어 있던 과정 담당 자리를 연결합니다.
- 미리 등록: 승인 본문에 `email`을 더한 모양. 201.
- 거절: `{reason}` 필수(500자 이하).
- 수정: `{name, orgUnit, areas, status}`(`ACTIVE`·`INACTIVE`). 담당자의 영역은 한 사람당 0~1개.
- 리더는 관리자 역할이나 다른 조직의 리더 역할을 주거나 뺄 수 없습니다.
- 오류: 403 `ROLE_NOT_ALLOWED`, 409 `USER_NOT_PENDING`, 409 `USER_PENDING`(승인 대기 사용자는 승인·거절로만), 409 `EMAIL_DUPLICATE`, 403 `DOMAIN_NOT_ALLOWED`, 422 `LAST_ADMIN`(마지막 활성 관리자).

## 6. 기준 정보·공휴일 (`master/`)

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/businesses` | 로그인 | 사업 목록 `{id, name, order, active}` |
| GET | `/api/org-units` | 로그인 | 조직 단위 목록 `{id, name, order, active, isPublic}` |
| GET | `/api/areas` | 로그인 | 영역 목록 `{id, code, name, order, canViewOtherAreas, delegationEnabled, active}` |
| GET | `/api/holidays` | 로그인 | 그해 쉬는 날. `year`(기본 올해) → `[{id, date, name, source}]` |
| POST | `/api/admin/businesses` | 관리자 | 사업 등록 |
| PATCH | `/api/admin/businesses/{id}` | 관리자 | 사업 수정 |
| POST | `/api/admin/org-units` | 관리자 | 조직 단위 등록 |
| PATCH | `/api/admin/org-units/{id}` | 관리자 | 조직 단위 수정 |
| POST | `/api/admin/areas` | 관리자 | 영역 등록 |
| PATCH | `/api/admin/areas/{id}` | 관리자 | 영역 수정 (`code`는 등록 후 못 바꿈) |
| GET | `/api/admin/holidays/impact?date=` | 관리자 | 그날을 휴무일로 바꾸면 마감이 바뀔 할 일 수 |
| POST | `/api/admin/holidays` | 관리자 | 회사 휴무일 추가 `{date, name}` → 마감 재계산 |
| DELETE | `/api/admin/holidays/{id}` | 관리자 | 회사 휴무일 삭제 → 마감 재계산 |
| POST | `/api/admin/holidays/sync` | 관리자 | 공휴일 갱신 (공공데이터포털 특일 정보, 올해·내년) |
| GET | `/api/admin/holidays/sync-status` | 관리자 | 마지막 갱신 결과 |

- 기준 정보는 지우지 않고 `active=false`로 끕니다. 오류: 409 `NAME_DUPLICATE`, 409 `CODE_DUPLICATE`.
- 휴무일을 바꾸면 미완료이면서 마감이 오늘 이후인 할 일만 다시 계산합니다(`recalculatedTasks`).
- 공휴일 갱신은 하루 한 번 자동으로도 돕니다. 오류: 409 `HOLIDAY_DUPLICATE`, 403 `HOLIDAY_READONLY`(공휴일은 삭제 불가), 502 `HOLIDAY_SYNC_FAILED`.

## 7. 관리자 설정·감사 로그·설정 이전 (`admin/`, `importer/`)

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/admin/settings` | 관리자 | 설정 조회 |
| PATCH | `/api/admin/settings` | 관리자 | 보낸 항목만 수정 |
| POST | `/api/admin/settings/alert-test` | 관리자 | 메신저 알림 테스트 발송 |
| GET | `/api/admin/audit` | 관리자 | 감사 로그. `from`, `to`, `user`(이메일), `action`, 페이지 |
| GET | `/api/admin/export?kind=` | 관리자 | 설정 내보내기 (JSON 파일) |
| POST | `/api/admin/import?kind=&dryRun=true` | 관리자 | 설정 가져오기 미리보기 (multipart `file`). 적용은 `/api/admin/imports/{jobId}/apply` |

- 설정: `{authMode, allowedDomains, alertChannel, webhookConfigured, alertSendTime, dueSoonBusinessDays, timezone, questionLogRetentionDays}`. `authMode`·`alertChannel`·`webhookConfigured`·`timezone`은 읽기 전용(환경변수).
- 알림 테스트 실패는 502 `ALERT_SEND_FAILED`.
- 감사 로그 항목: `{id, at, actor, action, targetType, targetId, detail, changes}`. 할 일 처리, 승인, 배정 변경, 과정 삭제·복원, 가져오기, 설정 변경 등을 남깁니다.
- 내보내기 `kind`: `templates`(템플릿), `lists`(사업·조직 단위·영역), `settings`(설정). 서버마다 다른 ID 없이 이름·키로 찾으므로 다른 서버로 옮길 수 있습니다. 비밀값은 옮기지 않습니다.
- 가져오기는 파일에 없는 항목을 끄지 않고 알리기만 합니다. 템플릿이 쓰는 사업·영역이 없으면 그 줄은 오류입니다(목록을 먼저 가져오기).

## 8. 연동 API (`integration/`)

다른 시스템이 과정 진행 상황을 읽는 API입니다.

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| POST | `/api/admin/api-clients` | 관리자 | 서비스 토큰 발급. `{name, scope, businesses}` → 토큰 원문(`token`)은 이 응답에서만 한 번 |
| GET | `/api/admin/api-clients` | 관리자 | 토큰 목록 (원문 없음) |
| DELETE | `/api/admin/api-clients/{id}` | 관리자 | 토큰 폐기. 204 |
| GET | `/api/admin/api-clients/logs` | 관리자 | 연동 API 호출 기록. `clientId`, `from`, `to`, 페이지 |
| GET | `/api/integration/courses/summary` | 서비스 토큰 | 과정 요약 목록. `business`, `from`(종료일이 그날 이후) |
| GET | `/api/integration/courses/{externalKey}/summary` | 서비스 토큰 | 과정 하나 요약 |

- 요약: `{externalKey, total, done, overdue, dueSoon, awaitingReview, nextDue {title, dueDate, rawDate, shiftReason}, lastActivityAt}` (상시 업무 제외).
- 토큰은 `businesses`에 적은 사업만 볼 수 있습니다(빈 배열 = 모든 사업). 허용 밖 과정은 404.
- DB에는 토큰 원문 대신 해시와 앞 12자만 저장합니다. 토큰 없음·틀림·폐기는 401 `INVALID_TOKEN`. 모든 호출을 기록합니다.

## 9. 물어보기·문서 (NLP로 넘김, `ask/`)

물어보기 지식(분류·예시·Q&A·PDF)과 질문 기록은 NLP 서비스가 가지고 있습니다. Spring은 로그인·권한만 확인하고 **같은 경로·쿼리·본문으로 NLP(`AI_SERVER_URL`)에 넘기며, 응답은 NLP가 준 그대로**(snake_case) 돌려줍니다. 요청·응답 필드는 NLP 문서를 따릅니다.

| 메서드 | 경로 | 권한 |
|---|---|---|
| POST | `/api/ask`, `/api/ask/{logId}/select`, `/api/ask/{logId}/no-answer` | 로그인 |
| GET | `/api/examples`, `/api/documents`, `/api/documents/{id}/pages/{page}`, `/api/documents/{id}/file` | 로그인 |
| GET | `/api/admin/knowledge`, `/api/admin/questions`, `/api/admin/jobs/{jobId}` | 관리자 |
| POST | `/api/admin/documents`(PDF 업로드), `/api/admin/intents`, `/api/admin/examples`, `/api/admin/qa`, `/api/admin/questions/{id}/resolve` | 관리자 |
| PATCH | `/api/admin/ask-settings` (NLP `/api/admin/settings`로 넘김) | 관리자 |

- NLP에는 서비스 토큰(`Authorization: Bearer`)과 사용자 문맥(`X-Portal-Context`: 사용자·역할·볼 수 있는 사업)을 붙여 보냅니다. 브라우저 쿠키는 넘기지 않습니다.
- NLP에 연결할 수 없거나 NLP가 토큰을 거부하면 503 `NLP_UNAVAILABLE`, 응답이 늦으면(`NLP_TIMEOUT`, 기본 30초) 504 `NLP_TIMEOUT`.
- 질문 원문은 Spring 로그에 남기지 않습니다.

---

## 명세서와 다른 점

팀 API 명세서 v4 이후 구현하면서 달라진 부분입니다. 근거는 운영 측 질의응답·추가 답변, 그리고 명세서에 없어 팀이 정한 것(임시안)입니다.

### 명세서에 없어 추가한 API
| API | 근거 |
|---|---|
| `POST /api/tasks/{id}/claim`, `/claim/cancel`, `PUT /api/tasks/{id}/owner` | 운영 측 답변(11/16): 공통 업무를 할 일별로 맡을 사람을 정함 |
| `POST /api/tasks/{id}/attention/resolve` | 운영 측 요청: 「확인 필요」를 해결했다고 표시하는 버튼 |
| `POST /api/admin/users` | 운영 측 답변(11/16): 관리자가 사용자를 미리 등록 |

### 운영 측 답변으로 바뀐 것
| 항목 | 지금 동작 | 근거 |
|---|---|---|
| 가입 승인 | 승인하면서 `name` 필수 입력 | 운영 측 답변 (11/16) |
| 가입 거절 | `reason` 필수 (명세서는 선택) | 팀 결정 (11/20, 화면과 맞춤) |
| 역할 교체 | 관리자뿐 아니라 조직 단위 리더도 자기 조직 소속에게 (명세서는 관리자 전용) | 질의응답 12번 |
| 하루 1회 알림 | 「확인 필요」 단계 추가 | 운영 측 답변 (11/16) |
| 하루 1회 알림 | 담당자는 7일 안 마감도 포함, 임박은 매 영업일 | 운영 측 답변 (11/17) |

### 명세서에 없어 정한 것
| 항목 | 정한 내용 |
|---|---|
| 오류 코드 추가 | `NOT_FOUND`, `METHOD_NOT_ALLOWED`(없는 경로·방식도 같은 오류 형식), `CODE_DUPLICATE`, `USER_PENDING`, `EMAIL_DUPLICATE`, `TASK_NOT_NEEDS_ATTENTION`, `TASK_NOT_COMMON`, `TASK_ALREADY_CLAIMED`, `OWNER_NOT_ASSIGNEE` |
| 오류 `fields` 모양 | `[{field, message}]` |
| 시험용 로그인이 꺼졌을 때 | 403 `FORBIDDEN` |
| 허용 도메인이 비어 있을 때 | 제한 없음 |
| 서버가 받는 날짜 범위 | 2000-01-01 ~ 2100-12-31 |
| 가져오기 `dryRun=false` | 받지 않음(400). 미리보기 후 `apply`로만 적용 |
| 보관된 과정 변경 | 404 (복원 후 변경) |
| 목록 항목의 `canConfirm`·`canResolveAttention` | 화면이 버튼을 끌 수 있게 목록에도 추가 |
| 과정 경고 | `UNASSIGNED_AREA` 기준을 「할 일이 있는 영역」으로, `INACTIVE_USER` 추가 |
| 감사 로그 `changes`, 호출 기록 `clientId` | 응답 필드 추가 |
| 물어보기에서 NLP가 401을 줄 때 | 503 `NLP_UNAVAILABLE` (브라우저가 로그인 만료로 오해하지 않게) |
| 새 템플릿 항목 | 끝나지 않은 과정에 할 일 생성 |
| 잘못 만든 템플릿 항목 | 지우지 않고 「사용 안 함」 |
| 승인 대기 계정의 `/api/me` | 호출 가능 |
| 폐쇄된 조직 과정의 리더 알림 | 화면과 같게 모든 리더에게 |

### 명세서에 있지만 Spring이 직접 처리하지 않는 것
물어보기 관리(분류·Q&A·문서·미답변 질문 등)는 NLP 서비스가 원본을 가지므로, 위 「9. 물어보기·문서」의 경로만 NLP로 넘기고 나머지는 NLP 쪽 API를 따릅니다.
