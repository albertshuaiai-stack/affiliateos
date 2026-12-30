import { useRef, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Link, Navigate, useLocation, useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { authApi } from '@/api/auth';
import { isApiError } from '@/api/problem';
import { setSession } from '@/api/session';
import { useSession } from '@/app/useSession';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { loginSchema, type LoginValues } from '@/features/auth/schemas';
import { clearSessionExpired, hasSessionExpiredNotice } from '@/features/auth/session-expired';
import { env } from '@/lib/env';
import { sanitizeNextPath } from '@/lib/navigation';

/** 登录（设计 §5.1 A）：邮箱+密码；next 仅站内相对路径；错误按 code 映射中文文案。 */
export function LoginPage() {
  const session = useSession();
  const navigate = useNavigate();
  const location = useLocation();
  const queryClient = useQueryClient();
  const submittingRef = useRef(false);
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<LoginValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: { email: '', password: '' },
  });

  const nextParam = new URLSearchParams(location.search).get('next');
  const sessionExpired = hasSessionExpiredNotice();

  const onSubmit = handleSubmit(async (values) => {
    submittingRef.current = true;
    setSubmitting(true);
    setSubmitError(null);
    try {
      const response = await authApi.login(values);
      // 登录成功：先清空上一个会话/用户的查询缓存（防跨用户残留），再保存会话并回跳 next（站内相对路径）
      queryClient.clear();
      setSession(response);
      clearSessionExpired();
      navigate(sanitizeNextPath(nextParam), { replace: true });
    } catch (error) {
      submittingRef.current = false;
      setSubmitError(isApiError(error) ? error.message : '登录失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  });

  // 已登录访问 /login → 重定向 /（提交成功后的跳转由上面的 navigate 负责，避免与 next 竞争）
  if (session.accessToken && !submittingRef.current) {
    return <Navigate to="/" replace />;
  }

  return (
    <main className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-sm">
        <CardHeader>
          <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
          <CardTitle>
            <h1 className="text-xl font-semibold">登录</h1>
          </CardTitle>
          <CardDescription>使用工作邮箱登录 AffiliateOS 运营控制台</CardDescription>
        </CardHeader>
        <CardContent>
          {sessionExpired ? (
            <p
              role="alert"
              className="mb-4 rounded-md border border-warning/40 bg-warning/10 px-3 py-2 text-sm"
            >
              会话已过期，请重新登录。
            </p>
          ) : null}
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="space-y-4"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="login-email">邮箱</Label>
              <Input
                id="login-email"
                type="email"
                autoComplete="email"
                aria-invalid={errors.email ? true : undefined}
                aria-describedby={errors.email ? 'login-email-error' : undefined}
                {...register('email')}
              />
              {errors.email ? (
                <p id="login-email-error" role="alert" className="text-xs text-destructive">
                  {errors.email.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="login-password">密码</Label>
              <Input
                id="login-password"
                type="password"
                autoComplete="current-password"
                aria-invalid={errors.password ? true : undefined}
                aria-describedby={errors.password ? 'login-password-error' : undefined}
                {...register('password')}
              />
              {errors.password ? (
                <p id="login-password-error" role="alert" className="text-xs text-destructive">
                  {errors.password.message}
                </p>
              ) : null}
            </div>
            {submitError ? (
              <p
                role="alert"
                className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive"
              >
                {submitError}
              </p>
            ) : null}
            <Button type="submit" className="w-full" loading={submitting}>
              登录
            </Button>
          </form>
          <div className="mt-4 flex items-center justify-between text-xs">
            <Link to="/register" className="text-primary underline-offset-4 hover:underline">
              没有账号？去注册
            </Link>
            <span className="text-muted-foreground" title="暂未开放">
              忘记密码？请联系管理员
            </span>
          </div>
        </CardContent>
      </Card>
    </main>
  );
}
