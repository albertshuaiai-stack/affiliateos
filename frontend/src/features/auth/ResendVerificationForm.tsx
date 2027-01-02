import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { authApi } from '@/api/auth';
import { isApiError } from '@/api/problem';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { resendVerificationSchema, type ResendVerificationValues } from '@/features/auth/schemas';
import { useI18n } from '@/i18n/useI18n';

type SendStatus = 'idle' | 'sending' | 'sent' | 'error';

/** 重发验证邮件（注册成功页 / 邮箱验证失败页共用；202 为通用响应，不泄露账号是否存在）。 */
export function ResendVerificationForm({ defaultEmail = '' }: { defaultEmail?: string }) {
  const { t } = useI18n();
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<ResendVerificationValues>({
    resolver: localizedZodResolver(resendVerificationSchema),
    defaultValues: { email: defaultEmail },
  });
  const [status, setStatus] = useState<SendStatus>('idle');
  const [message, setMessage] = useState('');

  const onSubmit = handleSubmit(async (values) => {
    setStatus('sending');
    setMessage('');
    try {
      await authApi.resendVerification(values.email);
      setStatus('sent');
      setMessage(t('auth.resend.sent'));
    } catch (error) {
      setStatus('error');
      setMessage(isApiError(error) ? error.message : t('auth.resend.failed'));
    }
  });

  return (
    <form
      onSubmit={(event) => {
        void onSubmit(event);
      }}
      className="space-y-3 text-left"
      noValidate
    >
      <div className="space-y-1.5">
        <Label htmlFor="resend-email">{t('auth.resend.email')}</Label>
        <Input
          id="resend-email"
          type="email"
          autoComplete="email"
          aria-invalid={errors.email ? true : undefined}
          aria-describedby={errors.email ? 'resend-email-error' : undefined}
          {...register('email')}
        />
        {errors.email ? (
          <p id="resend-email-error" role="alert" className="text-xs text-destructive">
            {errors.email.message}
          </p>
        ) : null}
      </div>
      <Button type="submit" loading={status === 'sending'}>
        {t('auth.resend.submit')}
      </Button>
      {message ? (
        <p
          role={status === 'error' ? 'alert' : 'status'}
          className={
            status === 'error' ? 'text-sm text-destructive' : 'text-sm text-muted-foreground'
          }
        >
          {message}
        </p>
      ) : null}
    </form>
  );
}
