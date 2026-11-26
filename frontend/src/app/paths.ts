/** 라우트 경로는 이 상수로만 쓴다. /my-tasks 는 물어보기가 가리키는 경로라 바꾸지 않는다. */
export const paths = {
  login: '/login',
  pending: '/pending',
  myTasks: '/my-tasks',
  courses: '/courses',
  notices: '/notices',
  docs: '/docs',
  /** 문서 보기. 이동할 때는 `generatePath(paths.docDetail, { id })` */
  docDetail: '/docs/:id',
  leader: '/leader',
  adminUsers: '/admin/users',
  adminCourses: '/admin/courses',
  adminImport: '/admin/import',
  adminTemplates: '/admin/templates',
  adminDocs: '/admin/docs',
  adminAsk: '/admin/ask',
  adminMaster: '/admin/master',
  adminSystem: '/admin/system',
} as const;
