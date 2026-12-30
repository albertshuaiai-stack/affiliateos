import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { env } from '@/lib/env';

/** F0 占位页：登录表单、会话状态机与错误映射在 F1 接入（等 G1 权限接口 + §3.4 状态机接线）。 */
export function LoginPlaceholderPage() {
  return (
    <main className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-sm">
        <CardHeader>
          <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
          <CardTitle>
            <h1 className="text-xl font-semibold">登录</h1>
          </CardTitle>
          <CardDescription>AffiliateOS 内部运营控制台</CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm leading-6 text-muted-foreground">
          <p>当前为 F0 前端基础设施骨架，登录表单与会话流程将在 F1 接入。</p>
          <p className="text-xs">
            依赖：G1 权限上下文接口（GET /api/v1/workspaces/&#123;ws&#125;/me）由后端提供。
          </p>
        </CardContent>
      </Card>
    </main>
  );
}
