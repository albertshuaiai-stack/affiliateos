import { Outlet, useParams } from 'react-router';
import { env } from '@/lib/env';

/**
 * 应用外壳（F0 路由骨架）：顶栏 + 左侧导航 + 内容区。
 * F1 会接入登录态、工作区切换器、按 G1 permissions 渲染导航与面包屑；当前导航项为占位。
 */
const NAV_ITEMS = ['概览', 'Affiliate', 'Campaigns', 'Tracking', 'Commission', 'Analytics', '设置'];

export function AppShell() {
  const { ws } = useParams<{ ws: string }>();

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:top-2 focus:left-2 focus:z-50 focus:rounded-md focus:bg-primary focus:px-3 focus:py-2 focus:text-sm focus:text-primary-foreground"
      >
        跳到主要内容
      </a>
      <header className="flex h-14 shrink-0 items-center gap-4 border-b bg-card px-6">
        <span className="text-base font-semibold">{env.appName}</span>
        <span
          className="rounded-full border px-3 py-0.5 text-xs text-muted-foreground"
          title="F1 接入工作区切换器"
        >
          工作区：{ws ?? '未选择'}
        </span>
        <span className="ml-auto text-xs text-muted-foreground">
          F0 前端基础骨架 · 登录与权限由 F1 接入
        </span>
      </header>
      <div className="flex min-h-0 flex-1">
        <aside className="w-[220px] shrink-0 border-r bg-card p-4">
          <nav aria-label="主导航">
            <ul className="space-y-1">
              {NAV_ITEMS.map((item) => (
                <li
                  key={item}
                  aria-disabled="true"
                  className="rounded-md px-3 py-2 text-sm text-muted-foreground"
                >
                  {item}
                </li>
              ))}
            </ul>
          </nav>
          <p className="mt-4 px-3 text-xs leading-5 text-muted-foreground">
            导航项待 F1 按权限上下文（G1）渲染。
          </p>
        </aside>
        <main id="main-content" className="min-w-0 flex-1 p-6">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
