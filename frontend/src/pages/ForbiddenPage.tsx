import { Link } from 'react-router';
import { buttonVariants } from '@/components/ui/button-variants';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/I18nProvider';

/** 403 页面（设计 §4.3）：不展示内部 code/堆栈，不泄露资源是否存在。embedded 用于 AppShell 内渲染。 */
export function ForbiddenPage({ embedded = false }: { embedded?: boolean }) {
  const { t } = useI18n();
  const card = (
    <Card className="w-full max-w-md">
      <CardHeader>
        <p className="font-mono text-sm text-muted-foreground">403</p>
        <CardTitle>
          <h1 className="text-xl font-semibold">{t('auth.forbidden.title')}</h1>
        </CardTitle>
        <CardDescription>{t('auth.forbidden.desc')}</CardDescription>
      </CardHeader>
      <CardContent>
        <Link to="/" className={buttonVariants({ variant: 'outline' })}>
          {t('auth.backHome')}
        </Link>
      </CardContent>
    </Card>
  );
  if (embedded) return <div className="flex justify-center py-8">{card}</div>;
  return <main className="flex min-h-screen items-center justify-center p-6">{card}</main>;
}
