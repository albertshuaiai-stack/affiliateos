import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F4 · 对账快照（/tracking/reconciliation）', () => {
  it('OWNER：日期范围内记录（花费/点击/转化/佣金/指标/状态标记）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/tracking/reconciliation?dateFrom=2026-12-27&dateTo=2026-12-29']);
    expect(await screen.findByText('2026-12-29')).toBeInTheDocument();
    expect(screen.getByText('2026-12-28')).toBeInTheDocument();
    expect(screen.getByText('2026-12-27')).toBeInTheDocument();
    // 表头 + 3 条
    await waitFor(() => {
      expect(screen.getAllByRole('row')).toHaveLength(4);
    });
    expect(screen.getByText('20.00 USD')).toBeInTheDocument();
    expect(screen.getByText('100 / 5000')).toBeInTheDocument();
    expect(screen.getByText('3 / 1 / 0 / 0')).toBeInTheDocument();
    expect(screen.getByText('0.9000 / 0.1800 / 6.6667 / 0.0300')).toBeInTheDocument();
    // OK 两条 → 「正常」允许多个
    expect(screen.getAllByText('正常').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText('已标记')).toBeInTheDocument();
    expect(screen.getByText('数据 最新 / 完整性 完整')).toBeInTheDocument();
    expect(screen.getByText('数据 过期 / 完整性 部分')).toBeInTheDocument();
    expect(screen.getByText('2 项')).toBeInTheDocument();
  });

  it('OWNER：按 Offer 筛选（offer-2）→ 只留对应记录；空范围 → 空态', async () => {
    signInOwner();
    const { router } = renderApp([
      '/w/ws-1/tracking/reconciliation?dateFrom=2026-12-27&dateTo=2026-12-29',
    ]);
    expect(await screen.findByText('2026-12-29')).toBeInTheDocument();
    await screen.findByRole('option', { name: 'Yeah Main Offer' });
    fireEvent.change(screen.getByLabelText('按 Offer 筛选'), { target: { value: 'offer-2' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('offerId=offer-2');
    });
    expect(await screen.findByText('2026-12-28')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByText('2026-12-29')).toBeNull();
    });
    expect(screen.getAllByRole('row')).toHaveLength(2);

    // 无记录范围 → 含筛选的空态
    fireEvent.change(screen.getByLabelText('对账日起'), { target: { value: '2026-11-01' } });
    fireEvent.change(screen.getByLabelText('对账日止'), { target: { value: '2026-11-02' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    expect(await screen.findByText('没有匹配的对账记录')).toBeInTheDocument();
  });

  it('MEMBER（无 tracking:read）：直访 → 403 页面', async () => {
    signInOwner();
    renderApp(['/w/ws-2/tracking/reconciliation']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
