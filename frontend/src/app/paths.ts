/** 라우트 경로는 이 상수로만 쓴다. /my-tasks 는 물어보기가 가리키는 경로라 바꾸지 않는다. */
export const paths = {
  login: '/login',
  pending: '/pending',
  myTasks: '/my-tasks',
  adminUsers: '/admin/users',
} as const;
