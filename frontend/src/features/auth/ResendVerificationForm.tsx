import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { authApi } from '@/api/auth';
import { isApiError } from '@/api/problem';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { resendVerificationSchema, type ResendVerificationValues } from '@/features/auth/schemas';

type SendStatus = 'idle' | 'sending' | 'sent' | 'error';

/** 重发验证邮件（注册成功页 / 邮箱验证失败页共用；202 为通用响应，不泄露账号是否存在）。 */
export function ResendVerificationForm({ defaultEmail = '' }: { defaultEmail?: string }) {
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<ResendVerificationValues>({
    resolver: zodResolver(resendVerificationSchema),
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
      setMessage('如果该邮箱可以注册或尚未验证，验证邮件已重新发送，请查收。');
    } catch (error) {
      setStatus('error');
      setMessage(isApiError(error) ? error.message : '发送失败，请稍后重试');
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
        <Label htmlFor="resend-email">邮箱</Label>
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
        重新发送验证邮件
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
