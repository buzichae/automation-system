# 성능 측정 결과 (./gradlew perfTest)

- 데이터: 과정 320개, 할 일 20722건 (대용량 {course=300, course_area_manager=1125, task=20242, completion_log COMPLETE=5105, completion_log REVIEW=1860})
- 데이터 넣는 시간: 68.224초
- 방법: 모든 API 를 10바퀴 예열한 뒤 100바퀴 돌아가며 API마다 한 번씩 호출, MockMvc(서버 처리 시간), 테스트용 PostgreSQL 컨테이너
- 목표: p95 500ms 이하

| 역할 | API | p50 (ms) | p95 (ms) | 최대 (ms) | 결과 |
|---|---|---:|---:|---:|---|
| 담당자 | `GET /api/tasks/my` | 80.5 | 104.4 | 143.2 | 통과 |
| 담당자 | `GET /api/tasks/my?scope=all&status=OVERDUE` | 66.2 | 91.6 | 142.7 | 통과 |
| 담당자 | `GET /api/home/assignee` | 104.6 | 138.4 | 226.2 | 통과 |
| 리더 | `GET /api/tasks?scope=leader` | 144.8 | 188.3 | 306.0 | 통과 |
| 리더 | `GET /api/tasks?scope=leader&status=AWAITING_REVIEW` | 93.0 | 147.9 | 178.8 | 통과 |
| 리더 | `GET /api/home/leader` | 144.4 | 210.7 | 334.5 | 통과 |
| 리더 | `GET /api/home/leader/feed` | 84.3 | 127.2 | 255.6 | 통과 |
| 리더 | `GET /api/courses` | 57.5 | 78.6 | 105.9 | 통과 |
| 관리자 | `GET /api/tasks?scope=leader (전체)` | 126.2 | 174.0 | 272.5 | 통과 |
| 관리자 | `GET /api/tasks?scope=leader&q=과정 (검색, 마감 늦은 순)` | 29.3 | 38.2 | 49.5 | 통과 |
| 관리자 | `GET /api/admin/courses` | 49.1 | 72.1 | 109.9 | 통과 |
| 관리자 | `GET /api/courses/{id}/tasks` | 54.9 | 74.8 | 92.3 | 통과 |
| 관리자 | `GET /api/tasks/{id}` | 42.4 | 57.6 | 68.4 | 통과 |
| 관리자 | `POST /api/tasks/{id}/complete` | 62.0 | 89.2 | 142.4 | 통과 |

## 환경과 해석

- 측정일 2026-11-17, 개발 PC(Windows 10, Docker Desktop), Spring 과 테스트용 PostgreSQL 16 + pgvector 컨테이너가 같은 PC. 운영 Mac(M1 8GB)에서는 다시 재야 한다
- MockMvc 라 네트워크·브라우저 시간은 빠진 서버 처리 시간(세션 확인·권한·SQL·JSON 포함). 동시 사용자 부하는 `k6-main-apis.js` 로 띄운 서버에서 잰다
- 실행 계획(EXPLAIN ANALYZE) 기준 `GET /api/tasks/my` 의 목록 SQL 은 약 15ms, 나머지는 세션·권한·담당자 조회·JSON 시간
- API 하나씩 몰아서 재면 JIT·GC·Docker VM 의 잠깐 멈춤이 한 API 에 몰려 p95 가 1초 넘게 튀는 일이 있어(같은 API 다음 측정은 0.2초), 모든 API 를 돌아가며 잰다
- 다시 재기: `cd backend && ./gradlew perfTest` → `build/reports/perf/result.md`
