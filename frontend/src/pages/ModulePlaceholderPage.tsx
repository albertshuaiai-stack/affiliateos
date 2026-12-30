import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

interface ModulePlaceholderPageProps {
  title: string;
  description: string;
}

/** 业务模块占位页（F1 外壳阶段）：接口就绪后由 F2–F5 替换为真实页面（空态而非 500）。 */
export function ModulePlaceholderPage({ title, description }: ModulePlaceholderPageProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h1 className="text-xl font-semibold">{title}</h1>
        </CardTitle>
        <CardDescription>模块待上线</CardDescription>
      </CardHeader>
      <CardContent className="text-sm leading-6 text-muted-foreground">
        <p>{description}</p>
      </CardContent>
    </Card>
  );
}
