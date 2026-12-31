import { Link } from 'react-router';
import { buttonVariants } from '@/components/ui/button-variants';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/I18nProvider';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';

/** 404 页面骨架（设计 §4.3）：不展示堆栈。 */
export function NotFoundPage() {
  const { t } = useI18n();
  useDocumentTitle('auth.notFound.title');
  return (
    <main className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-md">
        <CardHeader>
          <p className="font-mono text-sm text-muted-foreground">404</p>
          <CardTitle>
            <h1 className="text-xl font-semibold">{t('auth.notFound.title')}</h1>
          </CardTitle>
          <CardDescription>{t('auth.notFound.desc')}</CardDescription>
        </CardHeader>
        <CardContent>
          <Link to="/" className={buttonVariants({ variant: 'outline' })}>
            {t('auth.backHome')}
          </Link>
        </CardContent>
      </Card>
    </main>
  );
}
