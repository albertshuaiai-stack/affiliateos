import { afterEach, describe, expect, it } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import { overrideWorkspaceMe, permissionsWithout, signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

/** F5：Commission 只读骨架/占位（4.7 待接口）；Analytics 概览已接 4.10.1/4.10.2 实际 API；as-of / 收入仍为门禁禁用态。 */
const F5_PERMISSIONS = [...permissionsWithout(), 'commission:read'];

afterEach(() => {
  resetAuthState();
});

describe('F5 只读骨架 / 门禁占位（4.7 Commission、4.10 Analytics）', () => {
  it('有权限：/commission → /commission/transactions；子导航 6 项 + 占位页 + 侧栏入口', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', F5_PERMISSIONS, ['OWNER']);
    const { router } = renderApp(['/w/ws-1/commission']);
    expect(await screen.findByRole('heading', { name: 'Commission' })).toBeInTheDocument();
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/commission/transactions');
    });
    for (const name of ['分录', '事实', '结算单', '调整', '截至报表', '对账']) {
      expect(screen.getByRole('link', { name })).toBeInTheDocument();
    }
    expect(await screen.findByRole('heading', { name: '佣金分录' })).toBeInTheDocument();
    expect(screen.getByText(/佣金分录与金额明细稍后开放/)).toBeInTheDocument();
    // 侧栏按权限显示 Commission / Analytics（fixture OWNER 含 analytics:read）
    expect(screen.getByRole('link', { name: 'Commission' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Analytics' })).toBeInTheDocument();
  });

  it('门禁占位：as-of（口径确认中）、收入（利润口径确认中）；概览为真实数据区（不含任何试算数字）', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', F5_PERMISSIONS, ['OWNER']);

    const first = renderApp(['/w/ws-1/commission/as-of']);
    expect(await screen.findByText('截至报表（as-of）暂未开放')).toBeInTheDocument();
    expect(screen.getByText(/业务发生时间与系统记录时间的区分/)).toBeInTheDocument();
    first.unmount();

    const second = renderApp(['/w/ws-1/analytics/revenue']);
    expect(await screen.findByText('收入报表暂未开放')).toBeInTheDocument();
    expect(screen.getByText(/暂不展示利润相关指标/)).toBeInTheDocument();
    second.unmount();

    renderApp(['/w/ws-1/analytics/overview']);
    expect(await screen.findByText('整体状态')).toBeInTheDocument();
    expect(screen.getByText('指标卡稍后开放')).toBeInTheDocument();
    expect(
      screen.getByText(/核心指标（花费、点击、转化、佣金与回报）稍后在此展示/),
    ).toBeInTheDocument();
  });

  it('有权限：/analytics → /analytics/overview；子导航 5 项', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/analytics']);
    expect(await screen.findByRole('heading', { name: 'Analytics' })).toBeInTheDocument();
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/analytics/overview');
    });
    for (const name of ['概览', '表现', '收入', '异常', '导出']) {
      expect(screen.getByRole('link', { name })).toBeInTheDocument();
    }
    expect(screen.getByRole('link', { name: 'Analytics' })).toBeInTheDocument();
    expect(await screen.findByText('整体状态')).toBeInTheDocument();
  });

  it('无权限：Commission（OWNER fixture 未含 commission:read）/ Analytics（去掉 analytics:read；MEMBER 亦无）→ 403 页面', async () => {
    signInOwner();
    const first = renderApp(['/w/ws-1/commission/transactions']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
    first.unmount();

    overrideWorkspaceMe('ws-1', permissionsWithout('analytics:read', 'analytics:manage'), [
      'CUSTOM',
    ]);
    const second = renderApp(['/w/ws-1/analytics/overview']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
    second.unmount();

    renderApp(['/w/ws-2/analytics/revenue']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
