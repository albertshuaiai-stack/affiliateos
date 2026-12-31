import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { authApi } from '@/api/auth';
import { isApiError } from '@/api/problem';
import { buttonVariants } from '@/components/ui/button-variants';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { ResendVerificationForm } from '@/features/auth/ResendVerificationForm';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import { env } from '@/lib/env';

type VerifyStatus = 'idle' | 'verifying' | 'success' | 'failed';

/**
 * 邮箱验证（设计 §5.1 B）：`/verify-email?token=` 一次性 token，自动 POST 一次（ref 防 StrictMode 双发）；
 * 处理完立即用 replace 去掉 URL 上的 token；成功 → 提示去登录（不自动登录）；失败 → 重发入口。
 */
export function VerifyEmailPage() {
  const { t } = useI18n();
  useDocumentTitle('auth.verify.idleTitle');
  const [searchParams] = useSearchParams();
  const token = searchParams.get('token');
  const navigate = useNavigate();
  const attemptedRef = useRef(false);
  const [status, setStatus] = useState<VerifyStatus>(token ? 'verifying' : 'idle');
  const [errorMessage, setErrorMessage] = useState('');

  useEffect(() => {
    if (!token || attemptedRef.current) return;
    attemptedRef.current = true;
    authApi
      .verifyEmail(token)
      .then(
        () => {
          setStatus('success');
        },
        (error: unknown) => {
          setStatus('failed');
          setErrorMessage(isApiError(error) ? error.message : t('auth.verify.failed'));
        },
      )
      .finally(() => {
        // 一次性 token：处理完立即从 URL 移除（replace，不保留历史记录）
        navigate('/verify-email', { replace: true });
      });
  }, [token, navigate, t]);

  return (
    <main className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-md">
        <CardHeader>
          <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
          {status === 'verifying' ? (
            <>
              <CardTitle>
                <h1 className="text-xl font-semibold">{t('auth.verify.verifyingTitle')}</h1>
              </CardTitle>
              <CardDescription>{t('auth.verify.verifyingDesc')}</CardDescription>
            </>
          ) : null}
          {status === 'success' ? (
            <>
              <CardTitle>
                <h1 className="text-xl font-semibold">{t('auth.verify.successTitle')}</h1>
              </CardTitle>
              <CardDescription>{t('auth.verify.successDesc')}</CardDescription>
            </>
          ) : null}
          {status === 'failed' ? (
            <>
              <CardTitle>
                <h1 className="text-xl font-semibold">{t('auth.verify.failedTitle')}</h1>
              </CardTitle>
              <CardDescription>{errorMessage || t('auth.verify.failedDesc')}</CardDescription>
            </>
          ) : null}
          {status === 'idle' ? (
            <>
              <CardTitle>
                <h1 className="text-xl font-semibold">{t('auth.verify.idleTitle')}</h1>
              </CardTitle>
              <CardDescription>{t('auth.verify.idleDesc')}</CardDescription>
            </>
          ) : null}
        </CardHeader>
        <CardContent className="space-y-4 text-sm leading-6 text-muted-foreground">
          {status === 'success' ? (
            <Link to="/login" className={buttonVariants({ variant: 'outline' })}>
              {t('auth.verify.goLogin')}
            </Link>
          ) : null}
          {status === 'failed' || status === 'idle' ? (
            <>
              <ResendVerificationForm />
              <Link
                to="/login"
                className="inline-block text-primary underline-offset-4 hover:underline"
              >
                {t('auth.register.backToLogin')}
              </Link>
            </>
          ) : null}
        </CardContent>
      </Card>
    </main>
  );
}
