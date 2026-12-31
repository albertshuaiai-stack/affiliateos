import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/I18nProvider';

interface ModulePlaceholderPageProps {
  title: string;
  description: string;
}

/** 业务模块占位页（接口就绪后替换为真实页面；空态而非 500）。 */
export function ModulePlaceholderPage({ title, description }: ModulePlaceholderPageProps) {
  const { t } = useI18n();
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h1 className="text-xl font-semibold">{title}</h1>
        </CardTitle>
        <CardDescription>{t('placeholder.comingSoon')}</CardDescription>
      </CardHeader>
      <CardContent className="text-sm leading-6 text-muted-foreground">
        <p>{description}</p>
      </CardContent>
    </Card>
  );
}
