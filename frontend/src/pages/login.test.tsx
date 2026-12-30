import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { getSessionSnapshot, setSession } from '@/api/session';
import { ACCESS_TOKEN, REFRESH_TOKEN, PASSWORD, USER } from '@/test/msw/handlers';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

function fillLogin(email: string, password: string): void {
  fireEvent.change(screen.getByLabelText('邮箱'), { target: { value: email } });
  fireEvent.change(screen.getByLabelText('密码'), { target: { value: password } });
  fireEvent.click(screen.getByRole('button', { name: '登录' }));
}

async function openLogin(path = '/login') {
  const app = renderApp([path]);
  await screen.findByRole('heading', { name: '登录' });
  return app;
}

afterEach(() => {
  resetAuthState();
});

describe('登录页 /login', () => {
  it('空提交给出字段级校验错误', async () => {
    await openLogin();
    fireEvent.click(screen.getByRole('button', { name: '登录' }));
    expect(await screen.findByText('请输入邮箱')).toBeInTheDocument();
    expect(await screen.findByText('请输入密码')).toBeInTheDocument();
    expect(getSessionSnapshot().accessToken).toBeNull();
  });

  it('401 INVALID_CREDENTIALS → 统一文案“邮箱或密码错误”，不建立会话', async () => {
    await openLogin();
    fillLogin(USER.email, 'wrong-password');
    expect(await screen.findByText('邮箱或密码错误')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '登录' })).toBeInTheDocument();
    expect(getSessionSnapshot().accessToken).toBeNull();
    expect(localStorage.getItem('ao.refresh')).toBeNull();
  });

  it('登录成功：保存会话（access 内存 + refresh ao.refresh）并进入工作区选择', async () => {
    const { router } = await openLogin();
    fillLogin(USER.email, PASSWORD);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/choose-workspace');
    });
    expect(await screen.findByRole('heading', { name: '选择工作区' })).toBeInTheDocument();
    expect(getSessionSnapshot().accessToken).toBe(ACCESS_TOKEN);
    const stored = JSON.parse(localStorage.getItem('ao.refresh') ?? '{}') as { token?: string };
    expect(stored.token).toBe(REFRESH_TOKEN);
    expect(sessionStorage.getItem('ao.access') ?? '').toBe('');
  });

  it('登录成功按 next 回跳原页面（站内相对路径）', async () => {
    const { router } = await openLogin('/login?next=%2Fw%2Fws-1');
    fillLogin(USER.email, PASSWORD);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1');
    });
    expect(await screen.findByRole('heading', { name: 'Acme' })).toBeInTheDocument();
    // G1 权限上下文加载后，导航按权限渲染（OWNER: affiliate/campaigns/tracking）
    expect(await screen.findByRole('link', { name: 'Campaigns' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Tracking' })).toBeInTheDocument();
    expect(sessionStorage.getItem('ao.last-ws')).toBe('ws-1');
  });

  it('next 为外部地址时忽略（防开放重定向）', async () => {
    const { router } = await openLogin('/login?next=https%3A%2F%2Fevil.example%2Fsteal');
    fillLogin(USER.email, PASSWORD);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/choose-workspace');
    });
  });

  it('已登录访问 /login → 重定向首页', async () => {
    setSession({ accessToken: ACCESS_TOKEN, expiresIn: 900, refreshToken: REFRESH_TOKEN });
    const { router } = renderApp(['/login']);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/choose-workspace');
    });
    expect(await screen.findByRole('heading', { name: '选择工作区' })).toBeInTheDocument();
  });
});
