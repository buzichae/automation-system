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
import { RequireAuth } from './guards';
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
            { path: paths.leader, element: <LeaderHomePage /> },
            { path: paths.adminCourses, element: <AdminCoursesPage /> },
            { path: paths.adminImport, element: <AdminImportPage /> },
            { path: paths.adminTemplates, element: <AdminTemplatesPage /> },
            { path: paths.adminDocs, element: <AdminDocumentsPage /> },
            { path: paths.adminAsk, element: <AdminAskPage /> },
            { path: paths.adminMaster, element: <AdminMasterPage /> },
            { path: paths.adminSystem, element: <AdminSystemPage /> },
            { path: paths.adminUsers, element: <AdminUsersPage /> },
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
