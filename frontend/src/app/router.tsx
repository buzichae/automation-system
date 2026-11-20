import { createBrowserRouter, Navigate } from 'react-router';
import { env } from '@/config/env';
import { AdminAskPage } from '@/features/admin/ask';
import { AdminCoursesPage } from '@/features/admin/courses';
import { AdminDocumentsPage } from '@/features/admin/documents';
import { AdminImportPage } from '@/features/admin/imports';
import { AdminMasterPage } from '@/features/admin/master';
import { AdminSystemPage } from '@/features/admin/system';
import { AdminTemplatesPage } from '@/features/admin/templates';
import { AdminUsersPage } from '@/features/admin/users';
import { LoginPage, PendingPage } from '@/features/auth';
import { CourseTasksPage } from '@/features/courses';
import { DocumentsPage, DocumentViewerPage } from '@/features/documents';
import { LeaderHomePage } from '@/features/leader';
import { MyTasksPage } from '@/features/tasks';
import { queryClient } from '@/lib/query-client';
import { setSessionExpiredHandler } from '@/lib/api/session';
import { ComingSoonPage } from './pages/ComingSoonPage';
import { NotFoundPage } from './pages/NotFoundPage';
import { RequireAuth, RequireRole } from './guards';
import { AppLayout } from './layouts/AppLayout';
import { AuthLayout } from './layouts/AuthLayout';
import { paths } from './paths';

export const router = createBrowserRouter(
  [
    {
      element: <AuthLayout />,
      children: [
        { path: paths.login, element: <LoginPage /> },
        { path: paths.pending, element: <PendingPage /> },
      ],
    },
    {
      element: <RequireAuth />,
      children: [
        {
          element: <AppLayout />,
          children: [
            { path: paths.myTasks, element: <MyTasksPage /> },
            { path: paths.courses, element: <CourseTasksPage /> },
            { path: paths.notices, element: <ComingSoonPage title="공지" /> },
            { path: paths.docs, element: <DocumentsPage /> },
            { path: paths.docDetail, element: <DocumentViewerPage /> },
            // 리더·관리자 (가입 승인은 리더도 쓴다: 관리자는 「사용자와 승인」, 리더는 「가입 승인」 화면)
            {
              element: <RequireRole role="leader" />,
              children: [
                { path: paths.leader, element: <LeaderHomePage /> },
                { path: paths.adminUsers, element: <AdminUsersPage /> },
              ],
            },
            // 관리자 전용
            {
              element: <RequireRole role="admin" />,
              children: [
                { path: paths.adminCourses, element: <AdminCoursesPage /> },
                { path: paths.adminImport, element: <AdminImportPage /> },
                { path: paths.adminTemplates, element: <AdminTemplatesPage /> },
                { path: paths.adminDocs, element: <AdminDocumentsPage /> },
                { path: paths.adminAsk, element: <AdminAskPage /> },
                { path: paths.adminMaster, element: <AdminMasterPage /> },
                { path: paths.adminSystem, element: <AdminSystemPage /> },
              ],
            },
            // 없는 주소: 로그인한 뒤 앱 틀 안에서 안내 (로그인 전이면 RequireAuth가 로그인 화면으로 보낸다)
            { path: '*', element: <NotFoundPage /> },
          ],
        },
      ],
    },
    { path: '/', element: <Navigate to={paths.login} replace /> },
  ],
  { basename: env.basePath || undefined },
);

/** 세션 만료·비활성 계정 응답을 받으면 로그인 화면으로 보내고 안내 문구를 보인다 (CLAUDE.md) */
setSessionExpiredHandler(() => {
  queryClient.clear();
  void router.navigate(`${paths.login}?expired=1`, { replace: true });
});
