import { useParams } from 'react-router';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/** F0 工作区占位页：验证 AppShell 路由骨架；F1 接入工作区选择/切换与权限上下文。 */
export function WorkspaceHomePlaceholderPage() {
  const { ws } = useParams<{ ws: string }>();

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h1 className="text-xl font-semibold">工作区控制台（占位）</h1>
        </CardTitle>
        <CardDescription>当前工作区：{ws ?? '—'}</CardDescription>
      </CardHeader>
      <CardContent className="text-sm leading-6 text-muted-foreground">
        <p>
          AppShell 布局与路由骨架已就绪；导航、工作区切换器、权限门控（G1）与业务页面将在 F1–F5
          分阶段接入。
        </p>
      </CardContent>
    </Card>
  );
}
