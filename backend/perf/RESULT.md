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

# 동시 사용자 부하 (k6, 띄운 서버)

- 측정일 2026-11-18, 같은 개발 PC(Docker Desktop: CPU 8개·메모리 7.6GB). 운영 Mac(M1 8GB)에서는 다시 재야 한다
- 서버: `infra/compose.spring-local.yaml` 의 `spring`(메모리 상한 `1g`, `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError`) + 전용 DB `portal_spring`
- 데이터: 기본 예시 데이터 + 대용량(과정 300개 추가, 할 일 20242건)
- 방법: `k6-main-apis.js`. 가상 사용자는 담당자·리더·관리자를 돌아가며 맡아 그 역할의 조회 API 를 차례로 부름. k6 컨테이너를 같은 Docker 네트워크에 붙여 `http://spring:8080/portal` 로 호출 (브라우저·인터넷 구간은 빠짐)
- 목표: API마다 p95 500ms 이하, 실패율 1% 미만

| 상황 | 사용자 | 쉬는 시간 | 처리량 (요청/초) | 실패 | 가장 느린 API p95 | 결과 | Spring 메모리 최대 | CPU 평균 (Spring / DB) |
|---|---:|---|---:|---:|---|---|---:|---|
| 쉬지 않고 계속 부름 | 5 | 없음 | 41.5 | 0% | `tasks_leader` 381ms | 통과 | 495MiB | 82% / 369% |
| 쉬지 않고 계속 부름 | 10 | 없음 | 39.1 | 0% | `home_leader` 952ms | 4개 API 초과 | 545MiB | 113% / 639% |
| 실제 사용에 가깝게 | 50 | 요청마다 1.5~4.5초, 30초 동안 늘림 | 14.1 | 0% | `tasks_leader` 406ms | 통과 | 542MiB | 12% / 56% |
| 실제 사용에 가깝게 | 100 | 요청마다 1.5~4.5초, 30초 동안 늘림 | 26.3 | 0% | `home_leader` 1.22s | 9개 API 초과 | 545MiB | 46% / 281% |

50명 실행의 API별 p95 (ms): 담당자 `tasks_my` 147 · `tasks_my_overdue` 102 · `home_assignee` 210 / 리더 `tasks_leader` 406 · `tasks_awaiting_review` 182 · `home_leader` 382 · `home_leader_feed` 184 · `courses` 79 / 관리자 `tasks_all` 371 · `tasks_search` 65 · `admin_courses` 79

## 해석

- **이 PC 에서 버티는 양은 초당 약 40요청**이다. 5명이 쉬지 않고 부를 때와 10명일 때 처리량이 같고(41.5 → 39.1), 10명에서는 DB CPU 가 6.4코어로 꽉 차 응답만 길어진다. 병목은 **PostgreSQL CPU**(목록·홈의 상태 계산 SQL)이고 Spring CPU·메모리는 여유가 있다
- 사용자가 화면을 보며 몇 초에 한 번 누른다고 보면 **동시 사용자 50명까지 목표 통과**, 100명(초당 약 26요청이지만 몰리는 순간이 생김)부터 넘는다
- 가장 무거운 API 는 리더 범위 할 일 목록(`GET /api/tasks?scope=leader`)과 리더 홈(`GET /api/home/leader`). 더 줄여야 하면 이 두 SQL 부터 본다
- **메모리**: 모든 실행에서 Spring 컨테이너 최대 545MiB(상한 1GiB 의 53%), DB 는 167MiB 이하. `1g` 상한에서 여유가 충분하다
- 사용자를 0초에 한꺼번에 시작하면 모든 사용자의 로그인·첫 요청이 같은 순간에 몰려 그 API 들의 p95 만 1초 넘게 튄다(50명에서 확인). 실제 사용과 다르므로 `RAMP` 로 늘려 가며 잰다

## 다시 재기

```bash
# 저장소 루트. .env.spring-local 은 infra/spring-local.env.example 을 복사해 비밀번호 두 개를 넣는다
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml up -d --build --wait spring
docker compose --env-file .env.spring-local -f infra/compose.spring-local.yaml run --rm --no-deps spring --seed --seed-large
docker run --rm -i --network ax-portal-spring-local_default -e BASE_URL=http://spring:8080/portal   -e TEST_LOGIN_PASSWORD=<SPRING_LOCAL_LOGIN_PASSWORD 값> -e VUS=50 -e DURATION=2m -e THINK=3 -e RAMP=30s   grafana/k6:0.54.0 run - < backend/perf/k6-main-apis.js
docker stats   # 다른 창에서 메모리·CPU
```
