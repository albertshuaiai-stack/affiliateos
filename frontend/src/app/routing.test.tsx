import { afterEach, describe, expect, it } from 'vitest';
import { act } from 'react';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { clearSession, getSessionSnapshot, setSession } from '@/api/session';
import { ACCESS_TOKEN, REFRESH_TOKEN } from '@/test/msw/handlers';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

function signIn(): void {
  setSession({ accessToken: ACCESS_TOKEN, expiresIn: 900, refreshToken: REFRESH_TOKEN });
}

afterEach(() => {
  resetAuthState();
});

describe('路由守卫与会话', () => {
  it('未登录访问受保护路由 → /login?next=<原路径>', async () => {
    const { router } = renderApp(['/w/ws-1/campaigns?tab=ad-groups']);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/login');
    });
    expect(router.state.location.search).toBe(
      `?next=${encodeURIComponent('/w/ws-1/campaigns?tab=ad-groups')}`,
    );
    expect(await screen.findByRole('heading', { name: '登录' })).toBeInTheDocument();
  });

  it('未登录访问 /choose-workspace → /login?next=...', async () => {
    const { router } = renderApp(['/choose-workspace']);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/login');
    });
    expect(router.state.location.search).toBe('?next=%2Fchoose-workspace');
  });

  it('已登录（OWNER）访问模块占位页：按 G1 权限渲染导航', async () => {
    signIn();
    renderApp(['/w/ws-1/campaigns']);
    expect(await screen.findByRole('heading', { name: 'Campaigns' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Affiliate' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Tracking' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '首页' })).toBeInTheDocument();
    // fixture 的 OWNER 权限码含 analytics:read（4.10 实页接入后已补）；commission:read 仍未种子（4.7 待接入）
    expect(screen.getByRole('link', { name: 'Analytics' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Commission' })).toBeNull();
  });

  it('MEMBER 无 tracking:read：导航不显示 Tracking，直接访问 → 403 页面', async () => {
    signIn();
    renderApp(['/w/ws-2/tracking']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Tracking' })).toBeNull();
    expect(screen.getByRole('link', { name: 'Campaigns' })).toBeInTheDocument();
  });

  it('G1 返回 403（不可访问/不存在的 ws）→ 403 页面，不泄露存在性', async () => {
    signIn();
    renderApp(['/w/ws-unknown']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });

  it('/forbidden 与未知路由分别显示 403 / 404 页面（匿名可访问）', async () => {
    const first = renderApp(['/forbidden']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
    first.unmount();

    renderApp(['/this-route-does-not-exist']);
    expect(await screen.findByRole('heading', { name: '页面不存在' })).toBeInTheDocument();
  });

  it('会话过期（refresh 失败）：清查询缓存 → /login?next=原路径 + “会话已过期”提示', async () => {
    signIn();
    // 直接打开设置子页（/settings → /settings/profile 的重定向在 profile-workspace.test 覆盖）
    const { router, queryClient } = renderApp(['/w/ws-1/settings/profile']);
    expect(await screen.findByRole('heading', { name: '设置' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: '我的资料' })).toBeInTheDocument();

    act(() => {
      clearSession('refresh-failed');
    });

    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/login');
    });
    expect(router.state.location.search).toBe(
      `?next=${encodeURIComponent('/w/ws-1/settings/profile')}`,
    );
    expect(await screen.findByText('会话已过期，请重新登录。')).toBeInTheDocument();
    expect(getSessionSnapshot().accessToken).toBeNull();
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
  });

  it('退出登录：撤销会话（清 refresh/access）→ 回 /login，查询缓存清空', async () => {
    signIn();
    const { router, queryClient } = renderApp(['/w/ws-1']);
    expect(await screen.findByRole('heading', { name: 'Acme' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '退出登录' }));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/login');
    });
    expect(await screen.findByRole('heading', { name: '登录' })).toBeInTheDocument();
    expect(getSessionSnapshot().accessToken).toBeNull();
    expect(localStorage.getItem('ao.refresh')).toBeNull();
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
  });
});
