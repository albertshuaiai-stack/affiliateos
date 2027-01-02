import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F4 · 转化列表（/tracking/conversions）', () => {
  it('OWNER：列表（归因日/状态/匹配/佣金/版本）+ 测试数据标记 + 分页组件', async () => {
    signInOwner();
    renderApp(['/w/ws-1/tracking/conversions?dateFrom=2026-12-24&dateTo=2026-12-30&isTest=']);
    expect(await screen.findByText('EXT-1001')).toBeInTheDocument();
    expect(screen.getByText('EXT-9001')).toBeInTheDocument();
    expect(screen.getByText('测试')).toBeInTheDocument();
    const row = screen.getByText('EXT-1001').closest('tr') as HTMLElement;
    expect(within(row).getByText('待处理')).toBeInTheDocument();
    expect(within(row).getByText('已匹配')).toBeInTheDocument();
    expect(within(row).getByText('点击级')).toBeInTheDocument();
    expect(within(row).getByText('6.00 USD')).toBeInTheDocument();
    expect(within(row).getByText('59.99 USD')).toBeInTheDocument();
    expect(within(row).getByText('v1')).toBeInTheDocument();
    // 表头 + 5 条
    await waitFor(() => {
      expect(screen.getAllByRole('row')).toHaveLength(6);
    });
    // Campaign / Offer 链接；分页显示共 5 条
    expect(screen.getAllByRole('link', { name: 'camp-2' }).length).toBeGreaterThan(0);
    expect(screen.getAllByRole('link', { name: 'offer-1' }).length).toBeGreaterThan(0);
    expect(screen.getByText(/共 5 条/)).toBeInTheDocument();
  });

  it('OWNER：默认排除测试数据；筛选（状态 APPROVED）→ 应用 → 清除筛选', async () => {
    signInOwner();
    const { router } = renderApp([
      '/w/ws-1/tracking/conversions?dateFrom=2026-12-24&dateTo=2026-12-30',
    ]);
    expect(await screen.findByText('EXT-1001')).toBeInTheDocument();
    expect(screen.queryByText('EXT-9001')).toBeNull();

    fireEvent.change(screen.getByLabelText('按状态筛选'), { target: { value: 'APPROVED' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('status=APPROVED');
    });
    expect(await screen.findByText('EXT-1002')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByText('EXT-1001')).toBeNull();
    });

    fireEvent.click(screen.getByRole('button', { name: '清除筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('status=');
    });
    expect(await screen.findByText('EXT-1001')).toBeInTheDocument();
    // 仅测试数据（清除筛选后日期回到「最近 7 天」，此处显式固定归因日，避免跨日边界把夹具排除在窗口外）
    fireEvent.change(screen.getByLabelText('归因日起'), { target: { value: '2026-12-24' } });
    fireEvent.change(screen.getByLabelText('归因日止'), { target: { value: '2026-12-30' } });
    fireEvent.change(screen.getByLabelText('测试数据范围'), { target: { value: 'true' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('isTest=true');
    });
    expect(await screen.findByText('EXT-9001')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByText('EXT-1001')).toBeNull();
    });
  });

  it('OWNER：无匹配 → 空态（清除筛选）；点行「查看详情」进详情', async () => {
    signInOwner();
    const { router } = renderApp([
      '/w/ws-1/tracking/conversions?dateFrom=2026-11-01&dateTo=2026-11-02',
    ]);
    expect(await screen.findByText('没有匹配的转化')).toBeInTheDocument();
    // 筛选栏与空态各有一个「清除筛选」
    const clearButtons = screen.getAllByRole('button', { name: '清除筛选' });
    expect(clearButtons.length).toBeGreaterThanOrEqual(2);

    fireEvent.click(clearButtons[0]);
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('dateFrom=');
    });
    expect(await screen.findByText('EXT-1001')).toBeInTheDocument();
    const firstRow = screen.getByText('EXT-1001').closest('tr') as HTMLElement;
    fireEvent.click(within(firstRow).getByRole('link', { name: '查看详情' }));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/tracking/conversions/cv-1');
    });
  });

  it('MEMBER（无 tracking:read）：直访 → 403 页面', async () => {
    signInOwner();
    renderApp(['/w/ws-2/tracking/conversions']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
