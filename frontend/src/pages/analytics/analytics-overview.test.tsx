import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { overrideWorkspaceMe, permissionsWithout, signInOwner } from '@/test/affiliate';
import { API_BASE } from '@/test/msw/handlers';
import { server } from '@/test/msw/server';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F5 · Analytics 数据概览（4.10.1/4.10.2 实际 API：新鲜度 / 刷新 / 显示设置）', () => {
  it('OWNER：显示三源数据新鲜度 + 刷新记录 + 指标区 + 显示设置（可编辑）', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/overview']);

    expect(await screen.findByText('整体状态')).toBeInTheDocument();
    expect(screen.getByText('需要刷新')).toBeInTheDocument();
    expect(screen.getByText('费用数据')).toBeInTheDocument();
    expect(screen.getByText('转化数据')).toBeInTheDocument();
    expect(screen.getByText('收入数据')).toBeInTheDocument();
    expect(screen.getAllByText('已过期')).toHaveLength(2);
    expect(screen.getByText('新鲜')).toBeInTheDocument();
    expect(screen.getByText('2026-12-28')).toBeInTheDocument();

    // 刷新记录（run-2 PARTIAL 在前）
    expect(await screen.findByText('run-2')).toBeInTheDocument();
    expect(screen.getByText('部分')).toBeInTheDocument();
    expect(screen.getByText(/成功 9 \/ 共 10 天（失败 1）/)).toBeInTheDocument();
    expect(screen.getByText(/1 day failed: 2026-12-24/)).toBeInTheDocument();
    expect(screen.getByText('run-1')).toBeInTheDocument();

    // 指标区为 4.10.4 真实数据（无币种 → byCurrency 分组）
    expect(await screen.findByRole('heading', { name: '核心指标' })).toBeInTheDocument();
    expect(await screen.findByText(/按币种分别展示/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '币种 USD' })).toBeInTheDocument();

    // 手动刷新按钮可用；显示设置可编辑
    expect(screen.getByRole('button', { name: '立即刷新' })).toBeEnabled();
    expect(await screen.findByLabelText('显示时区')).toHaveValue('Asia/Shanghai');
    expect(screen.getByLabelText('周起始日')).toHaveValue('1');
    expect(screen.getByRole('button', { name: '保存显示设置' })).toBeEnabled();
  });

  it('手动刷新（同步 200）：填窗口 → 立即刷新 → toast + 新记录 + 新鲜度恢复', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/overview']);
    await screen.findByText('需要刷新');

    fireEvent.change(screen.getByLabelText('窗口开始（可选）'), {
      target: { value: '2026-12-20' },
    });
    fireEvent.change(screen.getByLabelText('窗口结束（可选）'), {
      target: { value: '2026-12-29' },
    });
    fireEvent.click(screen.getByRole('button', { name: '立即刷新' }));

    expect(await screen.findByText('刷新已完成。')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByText('数据新鲜')).toBeInTheDocument();
    });
    expect(await screen.findByText('run-3')).toBeInTheDocument();
    expect(screen.getAllByText('新鲜').length).toBeGreaterThanOrEqual(3);
  });

  it('409（已有刷新在执行）：中文错误提示，不新增记录', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    server.use(
      http.post(`${API_BASE}/workspaces/:ws/analytics/refresh`, () =>
        HttpResponse.json(
          { status: 409, title: 'Conflict', code: 'ANALYTICS_REFRESH_IN_PROGRESS' },
          { status: 409 },
        ),
      ),
    );
    renderApp(['/w/ws-1/analytics/overview']);
    await screen.findByText('需要刷新');
    fireEvent.click(screen.getByRole('button', { name: '立即刷新' }));

    expect(await screen.findByText('已有刷新正在执行，请稍后再试。')).toBeInTheDocument();
    expect(screen.queryByText('run-3')).toBeNull();
  });

  it('只读（有 analytics:read 无 analytics:manage）：无刷新按钮、显示设置只读、记录可见', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout('analytics:manage', 'analytics:export'), [
      'CUSTOM',
    ]);
    renderApp(['/w/ws-1/analytics/overview']);

    expect(await screen.findByText('需要刷新')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '立即刷新' })).toBeNull();
    expect(screen.getByText('只读：手动刷新需要管理权限。')).toBeInTheDocument();
    const timezone = await screen.findByLabelText('显示时区');
    expect(timezone).toBeDisabled();
    expect(screen.getByLabelText('周起始日')).toBeDisabled();
    expect(screen.getByText('只读：修改显示设置需要管理权限。')).toBeInTheDocument();
    expect(await screen.findByText('run-2')).toBeInTheDocument();
  });

  it('保存显示设置（PUT）：改时区 + 周起始日 → 保存 → toast 成功并回显', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/overview']);

    const timezone = await screen.findByLabelText('显示时区');
    fireEvent.change(timezone, { target: { value: 'America/New_York' } });
    fireEvent.change(screen.getByLabelText('周起始日'), { target: { value: '7' } });
    fireEvent.click(screen.getByRole('button', { name: '保存显示设置' }));

    expect(await screen.findByText('显示设置已保存。')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByLabelText('显示时区')).toHaveValue('America/New_York');
    });
    expect(screen.getByLabelText('周起始日')).toHaveValue('7');
  });
});

describe('F5 · 核心指标（4.10.4 overview：dataState/flags/disclosure；byCurrency；NULL 不显示 0）', () => {
  it('无币种 → 按币种分组（USD/CNY），不跨币种合计；数据状态/提示/披露可见；NULL 显示「—」', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/overview']);

    expect(await screen.findByText('数据状态')).toBeInTheDocument();
    expect(screen.getByText('暂定')).toBeInTheDocument();
    expect(screen.getAllByText('汇率缺失').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText(/不是净利润/).length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('币种 USD')).toBeInTheDocument();
    expect(screen.getByText('币种 CNY')).toBeInTheDocument();
    expect(screen.getByText(/不跨币种合并/)).toBeInTheDocument();

    // USD：花费/已批准佣金有值；EPC/ROAS/ROI/贡献毛利为 NULL → 「—」
    expect(screen.getByText('160.00 USD')).toBeInTheDocument();
    expect(screen.getByText('335.84 USD')).toBeInTheDocument();
    // CNY：负数金额保留符号
    expect(screen.getByText('1000.00 CNY')).toBeInTheDocument();
    expect(screen.getByText('-280.00 CNY')).toBeInTheDocument();
    expect(screen.getAllByText('—').length).toBeGreaterThanOrEqual(4);

    // 不出现跨币种相加（160 + 1000 不得被合计为 1160）
    expect(screen.queryByText(/1160/)).toBeNull();
    // 不出现被禁用的旧 flag / 名字
    expect(screen.queryByText('MISSING_FX')).toBeNull();
  });

  it('选择币种 USD → 单币种 KPI（不显示其它币种分组）；CVR/CTR 以百分比展示', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/overview']);
    await screen.findByText('数据状态');

    fireEvent.change(screen.getByLabelText('币种（可选）'), { target: { value: 'usd' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));

    await waitFor(() => {
      expect(screen.queryByText('币种 CNY')).toBeNull();
    });
    await waitFor(() => {
      expect(screen.getByText('币种：USD')).toBeInTheDocument();
    });
    expect(screen.queryByText(/按币种分别展示/)).toBeNull();
    expect(screen.getByText('160.00 USD')).toBeInTheDocument();
    expect(screen.getByText('17.78 USD')).toBeInTheDocument();
    expect(screen.getAllByText('2.00%').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('0.38%')).toBeInTheDocument();
  });

  it('空时间范围 → 空态 + 数据状态「未知」；日期倒置 → 客户端提示', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/overview']);
    await screen.findByText('数据状态');

    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2025-01-01' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2025-01-31' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));

    expect(await screen.findByText('所选时间范围内暂无指标数据')).toBeInTheDocument();
    expect(screen.getByText('未知')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2026-12-31' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-01' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    expect(await screen.findByText('开始日期不能晚于结束日期。')).toBeInTheDocument();
  });

  it('URL 为状态权威：初始 URL 的 currency 生效（单币种）；清除筛选后从 URL 移除并回到分币种展示', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    const { router } = renderApp(['/w/ws-1/analytics/overview?currency=USD']);
    await screen.findByText('数据状态');

    expect(await screen.findByText('币种：USD')).toBeInTheDocument();
    expect(screen.getByLabelText('币种（可选）')).toHaveValue('USD');
    expect(screen.queryByText('币种 CNY')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: '清除筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('currency=');
    });
    await waitFor(() => {
      expect(screen.getByText('币种 CNY')).toBeInTheDocument();
    });
    expect(screen.getByLabelText('币种（可选）')).toHaveValue('');
  });

  it('边界：单边日期 + currency 小写按大写处理（?dateFrom=…&currency=usd）；清除筛选后 URL 清空', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    const { router } = renderApp(['/w/ws-1/analytics/overview?dateFrom=2026-12-20&currency=usd']);
    await screen.findByText('数据状态');

    expect(await screen.findByText('币种：USD')).toBeInTheDocument();
    expect(screen.getByLabelText('币种（可选）')).toHaveValue('USD');
    expect(await screen.findByText('时间窗：2026-12-20 ~ 2026-12-30')).toBeInTheDocument();
    expect(screen.getByText('160.00 USD')).toBeInTheDocument();
    expect(screen.queryByText('币种 CNY')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: '清除筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('currency=');
    });
    expect(router.state.location.search).not.toContain('dateFrom=');
    await waitFor(() => {
      expect(screen.getByText('币种 CNY')).toBeInTheDocument();
    });
  });

  it('接口 400 → 中文提示（ErrorState）', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    server.use(
      http.get(`${API_BASE}/workspaces/:ws/analytics/overview`, () =>
        HttpResponse.json(
          { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
          { status: 400 },
        ),
      ),
    );
    renderApp(['/w/ws-1/analytics/overview']);
    expect(
      await screen.findByText('查询参数无效（日期范围不合法或超过 366 天）。'),
    ).toBeInTheDocument();
  });
});
