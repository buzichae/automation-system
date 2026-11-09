import { createBrowserRouter, Navigate } from 'react-router';
import { env } from '@/config/env';
import { AdminUsersPage } from '@/features/admin/users';
import { LoginPage, PendingPage } from '@/features/auth';
import { MyTasksPage } from '@/features/tasks';
import { queryClient } from '@/lib/query-client';
import { setSessionExpiredHandler } from '@/lib/api/session';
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
