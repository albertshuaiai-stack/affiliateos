import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { RouterProvider } from 'react-router/dom';
import { initSessionSync } from '@/api/session';
import { AppProviders } from '@/app/providers';
import { createAppRouter } from '@/app/router';
import '@/index.css';

// 跨标签页会话监听（BroadcastChannel + storage 事件）；F1 再接入启动恢复/路由守卫。
initSessionSync();

const router = createAppRouter();
const container = document.getElementById('root');
if (!container) {
  throw new Error('Root container #root not found');
}

createRoot(container).render(
  <StrictMode>
    <AppProviders>
      <RouterProvider router={router} />
    </AppProviders>
  </StrictMode>,
);
