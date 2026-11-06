import { useState } from 'react';
import { useNavigate } from 'react-router';
import { paths } from '@/app/paths';
import { LoginCard } from '../components/LoginCard';
import { useLogin } from '../hooks';
import { loginErrorText } from '../messages';
import type { LoginInput } from '../api';

export function LoginPage() {
  const navigate = useNavigate();
  const loginMutation = useLogin();
  const [error, setError] = useState<string | null>(null);

  async function handleLogin(input: LoginInput) {
    setError(null);
    try {
      const { user } = await loginMutation.mutateAsync(input);
      navigate(user.status === 'PENDING' ? paths.pending : paths.myTasks, { replace: true });
    } catch (e) {
      setError(loginErrorText(e));
    }
  }

  return <LoginCard onSubmit={handleLogin} error={error} pending={loginMutation.isPending} />;
}
