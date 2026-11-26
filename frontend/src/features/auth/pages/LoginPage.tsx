import { useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useNavigate, useSearchParams } from 'react-router';
import { paths } from '@/app/paths';
import { LoginCard } from '../components/LoginCard';
import { useLogin } from '../hooks';
import { loginErrorText, SESSION_EXPIRED_NOTICE } from '../messages';
import type { LoginInput } from '../api';

export function LoginPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const queryClient = useQueryClient();
  const loginMutation = useLogin();
  const [error, setError] = useState<string | null>(null);

  // 로그인 화면에 들어오면 이전 사용자의 데이터가 남지 않게 캐시를 모두 비운다 (로그아웃·세션 만료 공통)
  useEffect(() => {
    queryClient.clear();
  }, [queryClient]);

  const notice = searchParams.get('expired') ? SESSION_EXPIRED_NOTICE : null;

  async function handleLogin(input: LoginInput) {
    setError(null);
    try {
      const { user } = await loginMutation.mutateAsync(input);
      navigate(user.status === 'PENDING' ? paths.pending : paths.myTasks, { replace: true });
    } catch (e) {
      setError(loginErrorText(e));
    }
  }

  return <LoginCard onSubmit={handleLogin} error={error} notice={error ? null : notice} pending={loginMutation.isPending} />;
}
