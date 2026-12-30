import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/msw/server';
import { API_BASE } from '@/test/msw/handlers';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('邮箱验证页 /verify-email', () => {
  it('带 token 自动 POST 一次（StrictMode 防双发），成功后清掉 URL token 并提示去登录', async () => {
    let calls = 0;
    server.use(
      http.post(`${API_BASE}/auth/verify-email`, () => {
        calls += 1;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { router } = renderApp(['/verify-email?token=good-token']);

    expect(await screen.findByRole('heading', { name: '邮箱已验证' })).toBeInTheDocument();
    await waitFor(() => {
      expect(router.state.location.search).toBe('');
    });
    expect(router.state.location.pathname).toBe('/verify-email');
    expect(calls).toBe(1);
    expect(screen.getByRole('link', { name: '去登录' })).toBeInTheDocument();
  });

  it('token 无效 → 提示链接无效/过期并提供重发入口', async () => {
    const { router } = renderApp(['/verify-email?token=bad-token']);

    expect(await screen.findByRole('heading', { name: '链接无效或已过期' })).toBeInTheDocument();
    await waitFor(() => {
      expect(router.state.location.search).toBe('');
    });

    fireEvent.change(screen.getByLabelText('邮箱'), { target: { value: 'owner@example.com' } });
    fireEvent.click(screen.getByRole('button', { name: '重新发送验证邮件' }));
    expect(await screen.findByText(/验证邮件已重新发送/)).toBeInTheDocument();
  });

  it('缺少 token → 显示重发入口（不调用验证接口）', async () => {
    renderApp(['/verify-email']);
    expect(await screen.findByRole('heading', { name: '邮箱验证' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '重新发送验证邮件' })).toBeInTheDocument();
  });
});
