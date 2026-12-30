import { Link } from 'react-router';
import { buttonVariants } from '@/components/ui/button-variants';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/** 403 页面（设计 §4.3）：不展示内部 code/堆栈，不泄露资源是否存在。embedded 用于 AppShell 内渲染。 */
export function ForbiddenPage({ embedded = false }: { embedded?: boolean }) {
  const card = (
    <Card className="w-full max-w-md">
      <CardHeader>
        <p className="font-mono text-sm text-muted-foreground">403</p>
        <CardTitle>
          <h1 className="text-xl font-semibold">无权限访问</h1>
        </CardTitle>
        <CardDescription>
          当前账号没有访问该页面或执行该操作的权限。如需开通，请联系工作区管理员。
        </CardDescription>
      </CardHeader>
      <CardContent>
        <Link to="/" className={buttonVariants({ variant: 'outline' })}>
          返回首页
        </Link>
      </CardContent>
    </Card>
  );
  if (embedded) return <div className="flex justify-center py-8">{card}</div>;
  return <main className="flex min-h-screen items-center justify-center p-6">{card}</main>;
}
