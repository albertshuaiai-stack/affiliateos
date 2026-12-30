import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setSession } from '@/api/session';
import { queryKeys } from '@/lib/queryKeys';
import { ACCESS_TOKEN, API_BASE, REFRESH_TOKEN, WORKSPACES } from '@/test/msw/handlers';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';
import { server } from '@/test/msw/server';

function signIn(): void {
  setSession({ accessToken: ACCESS_TOKEN, expiresIn: 900, refreshToken: REFRESH_TOKEN });
}

afterEach(() => {
  resetAuthState();
});

describe('工作区选择 / 创建 / 切换', () => {
  it('/choose-workspace：列出工作区并可进入', async () => {
    signIn();
    const { router } = renderApp(['/choose-workspace']);
    expect(await screen.findByRole('heading', { name: '选择工作区' })).toBeInTheDocument();
    const acme = await screen.findByRole('button', { name: /Acme/ });
    expect(screen.getByRole('button', { name: /Beta/ })).toBeInTheDocument();

    fireEvent.click(acme);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1');
    });
    expect(await screen.findByRole('heading', { name: 'Acme' })).toBeInTheDocument();
  });

  it('创建工作区（201）→ 进入新工作区', async () => {
    signIn();
    const { router } = renderApp(['/choose-workspace']);
    await screen.findByRole('heading', { name: '选择工作区' });

    fireEvent.change(screen.getByLabelText('工作区名称'), { target: { value: 'New Co' } });
    fireEvent.click(screen.getByRole('button', { name: '创建工作区' }));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-3');
    });
    expect(await screen.findByRole('heading', { name: 'New Co' })).toBeInTheDocument();
    expect(sessionStorage.getItem('ao.last-ws')).toBe('ws-3');
  });

  it('创建工作区名称必填（zod）', async () => {
    signIn();
    renderApp(['/choose-workspace']);
    await screen.findByRole('heading', { name: '选择工作区' });
    fireEvent.click(screen.getByRole('button', { name: '创建工作区' }));
    expect(await screen.findByText('请输入工作区名称')).toBeInTheDocument();
  });

  it('/ 且仅一个工作区 → 自动进入', async () => {
    server.use(http.get(`${API_BASE}/workspaces`, () => HttpResponse.json([WORKSPACES[0]])));
    signIn();
    const { router } = renderApp(['/']);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1');
    });
    expect(await screen.findByRole('heading', { name: 'Acme' })).toBeInTheDocument();
  });

  it('/ 且记住最近工作区（sessionStorage）→ 直接进入该工作区', async () => {
    sessionStorage.setItem('ao.last-ws', 'ws-2');
    signIn();
    const { router } = renderApp(['/']);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-2');
    });
    expect(await screen.findByRole('heading', { name: 'Beta' })).toBeInTheDocument();
    // MEMBER 权限：无 Tracking 导航
    expect(screen.queryByRole('link', { name: 'Tracking' })).toBeNull();
  });

  it('切换工作区：保留模块路径、重新取 G1、清除旧 ws 缓存（P1-1）', async () => {
    signIn();
    const { router, queryClient } = renderApp(['/w/ws-1/affiliate']);
    // F2 起 /w/:ws/affiliate → 平台目录（AffiliateLayout 子路由）
    expect(await screen.findByRole('heading', { name: '平台目录' })).toBeInTheDocument();
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/affiliate/networks');
    });
    expect(queryClient.getQueryCache().find({ queryKey: queryKeys.me('ws-1') })).toBeDefined();
    // 等下拉选项加载完（原生 select 只有存在的 option 才能被选中）
    expect(await screen.findByRole('option', { name: 'Beta' })).toBeInTheDocument();
    const select = screen.getByLabelText('切换工作区');
    expect(select).toHaveValue('ws-1');

    fireEvent.change(select, { target: { value: 'ws-2' } });

    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-2/affiliate/networks');
    });
    // 新 ws 的 G1（MEMBER）加载完成：仍可读平台目录（affiliate:read），无 Tracking 导航
    expect(await screen.findByRole('heading', { name: '平台目录' })).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByRole('link', { name: 'Tracking' })).toBeNull();
    });
    // 旧 ws 缓存已清除，且未跨 ws 复用
    expect(queryClient.getQueryCache().find({ queryKey: queryKeys.me('ws-1') })).toBeUndefined();
    expect(queryClient.getQueryCache().find({ queryKey: queryKeys.me('ws-2') })).toBeDefined();
    // 工作区列表缓存（非 ws 作用域）保留
    expect(queryClient.getQueryCache().find({ queryKey: queryKeys.workspaces() })).toBeDefined();
    expect(sessionStorage.getItem('ao.last-ws')).toBe('ws-2');
  });
});
