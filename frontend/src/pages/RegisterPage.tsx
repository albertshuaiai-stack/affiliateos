import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Link } from 'react-router';
import { authApi } from '@/api/auth';
import { isApiError } from '@/api/problem';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ResendVerificationForm } from '@/features/auth/ResendVerificationForm';
import { registerSchema, type RegisterValues } from '@/features/auth/schemas';
import { env } from '@/lib/env';

/** 注册（设计 §5.1 B）：202 后不自动登录 → 提示查收验证邮件；失败保留输入。 */
export function RegisterPage() {
  const [submittedEmail, setSubmittedEmail] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<RegisterValues>({
    resolver: zodResolver(registerSchema),
    defaultValues: { email: '', displayName: '', password: '', workspaceName: '' },
  });

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      const workspaceName = values.workspaceName?.trim();
      await authApi.register({
        email: values.email,
        displayName: values.displayName,
        password: values.password,
        workspaceName: workspaceName && workspaceName.length > 0 ? workspaceName : undefined,
      });
      setSubmittedEmail(values.email);
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : '注册失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  });

  if (submittedEmail) {
    return (
      <main className="flex min-h-screen items-center justify-center p-6">
        <Card className="w-full max-w-md">
          <CardHeader>
            <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
            <CardTitle>
              <h1 className="text-xl font-semibold">查收验证邮件</h1>
            </CardTitle>
            <CardDescription>
              如果该邮箱可以注册，验证邮件已发送到 {submittedEmail}。
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-4 text-sm leading-6 text-muted-foreground">
            <p>请点击邮件中的链接完成邮箱验证，然后返回登录（验证完成前账号无法登录）。</p>
            <ResendVerificationForm defaultEmail={submittedEmail} />
            <Link
              to="/login"
              className="inline-block text-primary underline-offset-4 hover:underline"
            >
              返回登录
            </Link>
          </CardContent>
        </Card>
      </main>
    );
  }

  return (
    <main className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-md">
        <CardHeader>
          <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
          <CardTitle>
            <h1 className="text-xl font-semibold">注册</h1>
          </CardTitle>
          <CardDescription>创建 AffiliateOS 账号；注册后需完成邮箱验证才能登录</CardDescription>
        </CardHeader>
        <CardContent>
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="space-y-4"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="register-email">邮箱</Label>
              <Input
                id="register-email"
                type="email"
                autoComplete="email"
                aria-invalid={errors.email ? true : undefined}
                aria-describedby={errors.email ? 'register-email-error' : undefined}
                {...register('email')}
              />
              {errors.email ? (
                <p id="register-email-error" role="alert" className="text-xs text-destructive">
                  {errors.email.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="register-display-name">显示名称</Label>
              <Input
                id="register-display-name"
                autoComplete="name"
                maxLength={120}
                aria-invalid={errors.displayName ? true : undefined}
                aria-describedby={errors.displayName ? 'register-display-name-error' : undefined}
                {...register('displayName')}
              />
              {errors.displayName ? (
                <p
                  id="register-display-name-error"
                  role="alert"
                  className="text-xs text-destructive"
                >
                  {errors.displayName.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="register-password">密码</Label>
              <Input
                id="register-password"
                type="password"
                autoComplete="new-password"
                maxLength={72}
                aria-invalid={errors.password ? true : undefined}
                aria-describedby={
                  errors.password ? 'register-password-error' : 'register-password-hint'
                }
                {...register('password')}
              />
              <p id="register-password-hint" className="text-xs text-muted-foreground">
                12–72 个字符
              </p>
              {errors.password ? (
                <p id="register-password-error" role="alert" className="text-xs text-destructive">
                  {errors.password.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="register-workspace-name">工作区名称（可选）</Label>
              <Input
                id="register-workspace-name"
                maxLength={120}
                autoComplete="organization"
                aria-invalid={errors.workspaceName ? true : undefined}
                {...register('workspaceName')}
              />
              {errors.workspaceName ? (
                <p role="alert" className="text-xs text-destructive">
                  {errors.workspaceName.message}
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
              注册
            </Button>
          </form>
          <p className="mt-4 text-xs">
            <Link to="/login" className="text-primary underline-offset-4 hover:underline">
              已有账号？去登录
            </Link>
          </p>
        </CardContent>
      </Card>
    </main>
  );
}
