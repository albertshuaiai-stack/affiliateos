import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { overrideWorkspaceMe, permissionsWithout, signInOwner } from '@/test/affiliate';
import { API_BASE } from '@/test/msw/handlers';
import { server } from '@/test/msw/server';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F5 · Analytics 表现报表（4.10.4 performance）', () => {
  it('默认按 Campaign：行/币种/指标 + meta（暂定/汇率缺失/披露）+ Campaign 行可进详情', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/performance']);

    expect(await screen.findByText('数据状态')).toBeInTheDocument();
    expect(screen.getByText('暂定')).toBeInTheDocument();
    expect(screen.getAllByText('汇率缺失').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText(/不是净利润/)).toBeInTheDocument();

    expect(await screen.findByText('US Cashback DRAFT')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'US Cashback DRAFT' })).toHaveAttribute(
      'href',
      '/w/ws-1/campaigns/camp-1',
    );
    expect(screen.getByText('UK Offer')).toBeInTheDocument();
    // USD 行：花费/佣金有值；ROAS/ROI/贡献毛利 NULL → 「—」（不显示 0）
    expect(screen.getByText('160.00 USD')).toBeInTheDocument();
    expect(screen.getByText('335.84 USD')).toBeInTheDocument();
    // CNY 行：负数金额保留符号
    expect(screen.getByText('1000.00 CNY')).toBeInTheDocument();
    expect(screen.getByText('-280.00 CNY')).toBeInTheDocument();
    expect(screen.getAllByText('—').length).toBeGreaterThanOrEqual(3);

    // 分页：共 2 条
    expect(screen.getByText(/共 2 条/)).toBeInTheDocument();
  });

  it('切换维度为 Offer → 重新查询（行变为 Offer 维度、不渲染 Campaign 链接）', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/performance']);
    await screen.findByText('US Cashback DRAFT');

    fireEvent.change(screen.getByLabelText('维度'), { target: { value: 'offer' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));

    expect(await screen.findByText('US Cashback')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByText('US Cashback DRAFT')).toBeNull();
    });
    expect(screen.queryByRole('link', { name: 'US Cashback' })).toBeNull();
    expect(screen.getByText(/共 1 条/)).toBeInTheDocument();
  });

  it('空时间范围 → 空态；日期倒置 → 客户端提示', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/performance']);
    await screen.findByText('US Cashback DRAFT');

    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2025-01-01' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2025-01-31' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    expect(await screen.findByText('所选条件下暂无表现数据')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2026-12-31' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-01' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    expect(await screen.findByText('开始日期不能晚于结束日期。')).toBeInTheDocument();
  });

  it('排序控件：默认花费降序（1000 CNY 在前）；切点击降序/升序改变行序；ROAS 升序时 NULL 排最后', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/performance']);
    await screen.findByText('US Cashback DRAFT');

    const bodyRows = () => screen.getAllByRole('row').slice(1);
    expect(within(bodyRows()[0]).getByText('UK Offer')).toBeInTheDocument();
    expect(within(bodyRows()[1]).getByText('US Cashback DRAFT')).toBeInTheDocument();

    // 点击降序：USD 2400 > CNY 800
    fireEvent.change(screen.getByLabelText('排序字段'), { target: { value: 'clicks' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(within(bodyRows()[0]).getByText('US Cashback DRAFT')).toBeInTheDocument();
    });

    // 点击升序：CNY 800 在前
    fireEvent.change(screen.getByLabelText('排序顺序'), { target: { value: 'asc' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(within(bodyRows()[0]).getByText('UK Offer')).toBeInTheDocument();
    });

    // ROAS 升序：CNY 0.72 在前；USD 为 NULL（不显示 0）→ 排最后
    fireEvent.change(screen.getByLabelText('排序字段'), { target: { value: 'roas' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(within(bodyRows()[0]).getByText('UK Offer')).toBeInTheDocument();
    });
    expect(within(bodyRows()[1]).getByText('US Cashback DRAFT')).toBeInTheDocument();
  });

  it('URL 为状态权威：初始 URL 的 sortBy/order 生效；应用筛选写回 URL（默认值从 URL 删除）；分页入 URL', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    const { router } = renderApp(['/w/ws-1/analytics/performance?sortBy=clicks&order=asc']);
    await screen.findByText('US Cashback DRAFT');

    const bodyRows = () => screen.getAllByRole('row').slice(1);
    // clicks 升序：CNY 800 在前
    expect(within(bodyRows()[0]).getByText('UK Offer')).toBeInTheDocument();
    expect(screen.getByLabelText('排序字段')).toHaveValue('clicks');
    expect(screen.getByLabelText('排序顺序')).toHaveValue('asc');

    // 应用 groupBy=offer + sortBy=cost（默认值）→ URL：groupBy=offer、sortBy 删除、order=asc 保留
    fireEvent.change(screen.getByLabelText('维度'), { target: { value: 'offer' } });
    fireEvent.change(screen.getByLabelText('排序字段'), { target: { value: 'cost' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('groupBy=offer');
    });
    expect(router.state.location.search).not.toContain('sortBy=');
    expect(router.state.location.search).toContain('order=asc');
    expect(await screen.findByText('US Cashback')).toBeInTheDocument();

    // 清回默认维度（campaign）→ groupBy 从 URL 删除
    fireEvent.change(screen.getByLabelText('维度'), { target: { value: 'campaign' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('groupBy=');
    });
  });

  it('边界：size 非法/负页码回退默认（20/0）；currency 小写按大写处理；输入小写应用后写回大写', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    const { router } = renderApp(['/w/ws-1/analytics/performance?size=999&page=-3&currency=usd']);
    await screen.findByText('US Cashback DRAFT');

    // size 999 不在 20/50/100 → 20；page=-3 → 0
    expect(screen.getByLabelText('每页条数')).toHaveValue('20');
    // currency=usd 按 USD 处理 → 仅 USD 行、单币种
    expect(screen.queryByText('UK Offer')).toBeNull();
    expect(screen.getByText('币种：USD')).toBeInTheDocument();
    expect(screen.getByText(/共 1 条/)).toBeInTheDocument();
    expect(screen.getByLabelText('币种（可选）')).toHaveValue('USD');

    // 输入小写 usd → 应用后 URL 写回大写
    fireEvent.change(screen.getByLabelText('币种（可选）'), { target: { value: 'usd' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('currency=USD');
    });
    expect(router.state.location.search).not.toContain('currency=usd');
  });

  it('边界：单边日期（只填开始 / 只填结束）不报错、入 URL 并查询（另一边按服务端默认）', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    const { router } = renderApp(['/w/ws-1/analytics/performance']);
    await screen.findByText('US Cashback DRAFT');

    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2026-12-20' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('dateFrom=2026-12-20');
    });
    expect(router.state.location.search).not.toContain('dateTo=');
    expect(screen.queryByText('开始日期不能晚于结束日期。')).toBeNull();
    expect(await screen.findByText('时间窗：2026-12-20 ~ 2026-12-30')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-25' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('dateTo=2026-12-25');
    });
    expect(router.state.location.search).not.toContain('dateFrom=');
    expect(await screen.findByText('时间窗：2026-12-01 ~ 2026-12-25')).toBeInTheDocument();
  });

  it('接口 400 → 中文提示（ErrorState）', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    server.use(
      http.get(`${API_BASE}/workspaces/:ws/analytics/performance`, () =>
        HttpResponse.json(
          { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
          { status: 400 },
        ),
      ),
    );
    renderApp(['/w/ws-1/analytics/performance']);
    expect(
      await screen.findByText('查询参数无效（日期范围不合法或超过 366 天）。'),
    ).toBeInTheDocument();
  });
});
