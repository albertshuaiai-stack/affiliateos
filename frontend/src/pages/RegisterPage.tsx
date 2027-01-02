import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { Link } from 'react-router';
import { authApi } from '@/api/auth';
import { isApiError } from '@/api/problem';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ResendVerificationForm } from '@/features/auth/ResendVerificationForm';
import { registerSchema, type RegisterValues } from '@/features/auth/schemas';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import { env } from '@/lib/env';

/** 注册（设计 §5.1 B）：202 后不自动登录 → 提示查收验证邮件；失败保留输入。 */
export function RegisterPage() {
  const { t } = useI18n();
  useDocumentTitle('auth.register.title');
  const [submittedEmail, setSubmittedEmail] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<RegisterValues>({
    resolver: localizedZodResolver(registerSchema),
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
      setSubmitError(isApiError(error) ? error.message : t('auth.register.failed'));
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
              <h1 className="text-xl font-semibold">{t('auth.register.sentTitle')}</h1>
            </CardTitle>
            <CardDescription>
              {t('auth.register.sentDesc', { email: submittedEmail })}
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-4 text-sm leading-6 text-muted-foreground">
            <p>{t('auth.register.sentBody')}</p>
            <ResendVerificationForm defaultEmail={submittedEmail} />
            <Link
              to="/login"
              className="inline-block text-primary underline-offset-4 hover:underline"
            >
              {t('auth.register.backToLogin')}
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
            <h1 className="text-xl font-semibold">{t('auth.register.title')}</h1>
          </CardTitle>
          <CardDescription>{t('auth.register.desc')}</CardDescription>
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
              <Label htmlFor="register-email">{t('auth.register.email')}</Label>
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
              <Label htmlFor="register-display-name">{t('auth.register.displayName')}</Label>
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
              <Label htmlFor="register-password">{t('auth.register.password')}</Label>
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
                {t('auth.register.passwordHint')}
              </p>
              {errors.password ? (
                <p id="register-password-error" role="alert" className="text-xs text-destructive">
                  {errors.password.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="register-workspace-name">{t('auth.register.workspaceName')}</Label>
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
              {t('auth.register.submit')}
            </Button>
          </form>
          <p className="mt-4 text-xs">
            <Link to="/login" className="text-primary underline-offset-4 hover:underline">
              {t('auth.register.hasAccount')}
            </Link>
          </p>
        </CardContent>
      </Card>
    </main>
  );
}
