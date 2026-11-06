import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { paths } from '@/app/paths';
import { LoginCard } from '../components/LoginCard';
import { useLogin } from '../hooks';
import { loginErrorText, SESSION_EXPIRED_NOTICE } from '../messages';
import type { LoginInput } from '../api';

export function LoginPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const loginMutation = useLogin();
  const [error, setError] = useState<string | null>(null);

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
