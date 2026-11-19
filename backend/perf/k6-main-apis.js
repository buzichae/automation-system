// 주요 API 부하 시험 (k6). 목표: 과정 300개·할 일 2만 건에서 응답 95%가 0.5초 이하.
//
// 준비 (개발·시연 DB 에서만. 운영 DB 에 넣지 않는다)
//   cd backend && ./gradlew reseedLarge      # 지우고 기본 + 대용량 예시 데이터
//   ./gradlew bootRun                        # 또는 docker compose 로 띄운 서버
//
// 실행 (k6 설치 없이 Docker 로)
//   docker run --rm -i --network host -e BASE_URL=http://localhost:8080/portal \
//     -e TEST_LOGIN_PASSWORD=<.env 의 값> grafana/k6:0.54.0 run - < backend/perf/k6-main-apis.js
//   Windows·Mac Docker Desktop 은 BASE_URL 을 http://host.docker.internal:8080/portal 로
//   infra/compose.spring-local.yaml 로 띄운 서버는 --network ax-portal-spring-local_default
//     -e BASE_URL=http://spring:8080/portal (측정 결과·명령: perf/RESULT.md)
//
// 조회만 부른다 (데이터를 바꾸지 않음). 사용자 수·시간은 VUS·DURATION 으로 바꾼다.
// THINK(초)를 주면 요청 사이에 0.5~1.5배 무작위로 쉰다 (실제 사용자처럼 화면을 보는 시간). 기본 0 = 쉬지 않고 계속 부름
// RAMP(예: 30s)를 주면 그동안 사용자를 0명에서 VUS 명까지 늘린 뒤 DURATION 동안 유지한다.
//   없으면 모든 사용자가 0초에 한꺼번에 로그인·첫 요청을 보내 그 순간만 몰려 p95 가 튄다
import http from 'k6/http';
import { check, fail, sleep } from 'k6';

const BASE = (__ENV.BASE_URL || 'http://localhost:8080/portal').replace(/\/$/, '');
const PASSWORD = __ENV.TEST_LOGIN_PASSWORD;
const USERS = {
  ASSIGNEE: __ENV.ASSIGNEE_EMAIL || 'user01@example.com',
  LEADER: __ENV.LEADER_EMAIL || 'lead01@example.com',
  ADMIN: __ENV.ADMIN_EMAIL || 'admin01@example.com',
};

// 역할별로 부를 API. name 은 결과 표에서 묶는 이름
const REQUESTS = {
  ASSIGNEE: [
    ['tasks_my', '/api/tasks/my'],
    ['tasks_my_overdue', '/api/tasks/my?scope=all&status=OVERDUE'],
    ['home_assignee', '/api/home/assignee'],
  ],
  LEADER: [
    ['tasks_leader', '/api/tasks?scope=leader'],
    ['tasks_awaiting_review', '/api/tasks?scope=leader&status=AWAITING_REVIEW'],
    ['home_leader', '/api/home/leader'],
    ['home_leader_feed', '/api/home/leader/feed'],
    ['courses', '/api/courses'],
  ],
  ADMIN: [
    ['tasks_all', '/api/tasks?scope=leader'],
    ['tasks_search', '/api/tasks?scope=leader&q=%EA%B3%BC%EC%A0%95&sort=dueDate,desc'],
    ['admin_courses', '/api/admin/courses'],
  ],
};

const thresholds = { http_req_failed: ['rate<0.01'] };
for (const role of Object.keys(REQUESTS)) {
  for (const [name] of REQUESTS[role]) {
    thresholds[`http_req_duration{name:${name}}`] = ['p(95)<500'];
  }
}

const VUS = Number(__ENV.VUS || 10);
const DURATION = __ENV.DURATION || '1m';
export const options = {
  ...(__ENV.RAMP
    ? { stages: [{ duration: __ENV.RAMP, target: VUS }, { duration: DURATION, target: VUS }] }
    : { vus: VUS, duration: DURATION }),
  // k6 는 기본으로 반복마다 쿠키 통을 비운다 → 첫 반복 뒤 세션 쿠키가 사라져 모두 401. 로그인 상태를 이어 가려고 끈다
  noCookiesReset: true,
  thresholds,
};

const ROLES = Object.keys(REQUESTS);
const THINK = Number(__ENV.THINK || 0);

function login(email) {
  const token = `${Math.random()}`.slice(2);
  const jar = http.cookieJar();
  jar.set(BASE, 'XSRF-TOKEN', token);
  const res = http.post(`${BASE}/api/auth/login`, JSON.stringify({ email, password: PASSWORD }), {
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token },
    tags: { name: 'login' },
  });
  if (res.status !== 200) {
    fail(`로그인 실패 ${email}: ${res.status}`);
  }
}

export function setup() {
  if (!PASSWORD) {
    fail('TEST_LOGIN_PASSWORD 환경변수가 필요합니다');
  }
}

// 가상 사용자마다 역할 하나로 로그인해 두고 (세션 쿠키는 VU 별 쿠키 통에 남음) 그 역할의 API 를 돌아가며 부른다
let loggedIn = false;
export default function () {
  const role = ROLES[(__VU - 1) % ROLES.length];
  if (!loggedIn) {
    login(USERS[role]);
    loggedIn = true;
  }
  for (const [name, path] of REQUESTS[role]) {
    const res = http.get(`${BASE}${path}`, { tags: { name } });
    check(res, { [`${name} 200`]: (r) => r.status === 200 });
    if (THINK > 0) {
      sleep(THINK * (0.5 + Math.random()));
    }
  }
}
