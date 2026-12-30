import { Link } from 'react-router';
import { buttonVariants } from '@/components/ui/button-variants';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/** 404 页面骨架（设计 §4.3）：不展示堆栈。 */
export function NotFoundPage() {
  return (
    <main className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-md">
        <CardHeader>
          <p className="font-mono text-sm text-muted-foreground">404</p>
          <CardTitle>
            <h1 className="text-xl font-semibold">页面不存在</h1>
          </CardTitle>
          <CardDescription>你访问的页面不存在，或链接已失效。</CardDescription>
        </CardHeader>
        <CardContent>
          <Link to="/" className={buttonVariants({ variant: 'outline' })}>
            返回首页
          </Link>
        </CardContent>
      </Card>
    </main>
  );
}
