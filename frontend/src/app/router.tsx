import { createBrowserRouter, Navigate } from 'react-router';
import { env } from '@/config/env';
import { LoginPage } from '@/features/auth';
import { AuthLayout } from './layouts/AuthLayout';
import { paths } from './paths';

export const router = createBrowserRouter(
  [
    {
      element: <AuthLayout />,
      children: [{ path: paths.login, element: <LoginPage /> }],
    },
    { path: '/', element: <Navigate to={paths.login} replace /> },
  ],
  { basename: env.basePath || undefined },
);
