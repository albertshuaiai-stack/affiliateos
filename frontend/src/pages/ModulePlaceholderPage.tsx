import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';

interface ModulePlaceholderPageProps {
  title?: string;
  description?: string;
  /** i18n：传 key 时按当前语言解析（推荐；title/description 保留兼容） */
  titleKey?: MessageKey;
  descriptionKey?: MessageKey;
}

/** 业务模块占位页（接口就绪后替换为真实页面；空态而非 500）。 */
export function ModulePlaceholderPage({
  title,
  description,
  titleKey,
  descriptionKey,
}: ModulePlaceholderPageProps) {
  const { t } = useI18n();
  const heading = titleKey ? t(titleKey) : (title ?? '');
  const body = descriptionKey ? t(descriptionKey) : (description ?? '');
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h1 className="text-xl font-semibold">{heading}</h1>
        </CardTitle>
        <CardDescription>{t('placeholder.comingSoon')}</CardDescription>
      </CardHeader>
      <CardContent className="text-sm leading-6 text-muted-foreground">
        <p>{body}</p>
      </CardContent>
    </Card>
  );
}
