import { afterEach, describe, expect, it } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('设置页 IA（小舍对齐稿 v1）：/settings → profile、子导航、我的资料、工作区、MEMBER 可见性', () => {
  it('OWNER：/settings 重定向 /settings/profile；6 个分区子导航；我的资料（权限码收进技术信息折叠）', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/settings']);
    expect(await screen.findByRole('heading', { name: '设置' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: '我的资料' })).toBeInTheDocument();
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/settings/profile');
    });
    expect(screen.getByText('owner@example.com')).toBeInTheDocument();
    expect(screen.getAllByText(/暂未开放/).length).toBeGreaterThanOrEqual(1);
    for (const name of ['我的资料', '成员与角色', '邀请', '工作区', '审计日志', '集成与流量源']) {
      expect(screen.getByRole('link', { name })).toBeInTheDocument();
    }
    // 权限码仅在「技术信息」折叠内（不再整页展示）
    expect(screen.getByText(/可用权限：共/)).toBeInTheDocument();
    expect(document.body.textContent ?? '').toContain('tracking:read');
  });

  it('OWNER：工作区只读（名称/slug/状态/暂未开放说明/密钥由环境变量配置）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/workspace']);
    expect(await screen.findByRole('heading', { name: '工作区信息' })).toBeInTheDocument();
    expect(screen.getByText('acme')).toBeInTheDocument();
    expect(screen.getAllByText('Acme').length).toBeGreaterThan(0);
    expect(screen.getByText('启用中')).toBeInTheDocument();
    expect(screen.getByText(/修改工作区名称 \/ 删除 \/ 转让工作区暂未开放/)).toBeInTheDocument();
    expect(screen.getByText(/由环境变量配置（不展示值）/)).toBeInTheDocument();
  });

  it('MEMBER（无 members:read / audit:read）：子导航只剩我的资料/工作区/集成；成员/审计页 403', async () => {
    signInOwner();
    const first = renderApp(['/w/ws-2/settings']);
    expect(await screen.findByRole('heading', { name: '我的资料' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '我的资料' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '工作区' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: '成员与角色' })).toBeNull();
    expect(screen.queryByRole('link', { name: '邀请' })).toBeNull();
    expect(screen.queryByRole('link', { name: '审计日志' })).toBeNull();
    first.unmount();

    const second = renderApp(['/w/ws-2/settings/members']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
    second.unmount();

    renderApp(['/w/ws-2/settings/audit']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
