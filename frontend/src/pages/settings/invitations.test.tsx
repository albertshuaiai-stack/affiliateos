import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('4.1/4.2 · 邀请（/settings/invitations）与接受（/invite/:token）', () => {
  it('OWNER：校验 → 创建邀请 → 一次性链接弹窗（SecretRevealDialog）→ 关闭后不可再查看', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/invitations']);
    expect(await screen.findByRole('heading', { name: '创建邀请' })).toBeInTheDocument();
    expect(screen.getByText(/邀请记录查询暂未开放/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '创建邀请' }));
    expect(
      await screen.findByText('请输入有效的邮箱地址（最多 320 个字符）。'),
    ).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('邮箱'), { target: { value: 'new@example.com' } });
    fireEvent.click(screen.getByRole('button', { name: '创建邀请' }));
    const title = await screen.findByText('邀请已创建：邀请链接仅显示一次');
    const dialog = title.closest('[role="dialog"]') as HTMLElement;
    expect(dialog).not.toBeNull();
    expect(
      within(dialog).getByText(/http:\/\/localhost:3000\/invite\/invtok-1-inv-1\?ws=ws-1/),
    ).toBeInTheDocument();
    expect(within(dialog).getByText(/仅显示一次，关闭后不可再查看/)).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('button', { name: '我已保存（关闭）' }));
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });
    expect(screen.queryByText(/invtok-1-inv-1/)).toBeNull();
  });

  it('OWNER：/invite/:token 接受邀请 → 加入并进首页；无效令牌 → 中文错误', async () => {
    signInOwner();
    const first = renderApp(['/w/ws-1/settings/invitations']);
    await screen.findByRole('heading', { name: '创建邀请' });
    fireEvent.change(screen.getByLabelText('邮箱'), { target: { value: 'new@example.com' } });
    fireEvent.click(screen.getByRole('button', { name: '创建邀请' }));
    const title = await screen.findByText('邀请已创建：邀请链接仅显示一次');
    const dialog = title.closest('[role="dialog"]') as HTMLElement;
    fireEvent.click(within(dialog).getByRole('button', { name: '我已保存（关闭）' }));
    first.unmount();

    const second = renderApp(['/invite/invtok-1-inv-1?ws=ws-1']);
    expect(await screen.findByRole('heading', { name: '接受工作区邀请' })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '接受邀请' }));
    expect(await screen.findByText('已加入工作区。')).toBeInTheDocument();
    await waitFor(() => {
      expect(second.router.state.location.pathname).toBe('/w/ws-1');
    });
    second.unmount();

    renderApp(['/invite/unknown-token?ws=ws-1']);
    await screen.findByRole('heading', { name: '接受工作区邀请' });
    fireEvent.click(screen.getByRole('button', { name: '接受邀请' }));
    expect(
      await screen.findByText('邀请链接无效或已过期，请联系工作区管理员重新邀请。'),
    ).toBeInTheDocument();
  });

  it('未登录 → 去登录（带 next 回跳本页）；缺少工作区参数 → 邀请链接无效', async () => {
    const first = renderApp(['/invite/tok-1?ws=ws-1']);
    expect(await screen.findByRole('heading', { name: '接受邀请' })).toBeInTheDocument();
    expect(screen.getByText(/请先登录/)).toBeInTheDocument();
    const loginLink = screen.getByRole('link', { name: '去登录' });
    expect(loginLink.getAttribute('href')).toMatch(/^\/login\?next=%2Finvite%2Ftok-1%3Fws%3Dws-1/);
    first.unmount();

    renderApp(['/invite/tok-1']);
    expect(await screen.findByRole('heading', { name: '邀请链接无效' })).toBeInTheDocument();
  });

  it('MEMBER（无 members:invite）：直访邀请页 → 403 页面', async () => {
    signInOwner();
    renderApp(['/w/ws-2/settings/invitations']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
