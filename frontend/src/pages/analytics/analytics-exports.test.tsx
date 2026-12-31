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

/** 列表内的状态/类型文本会和「状态筛选」的下拉选项重名 → 表格断言一律用 within(table)。 */
function table(): HTMLElement {
  return screen.getByRole('table');
}

describe('F5 · Analytics 导出（4.10.6：创建 job / 列表 / 下载 / 过期与配额）', () => {
  it('创建导出：客户端校验（必填/倒置/范围>366/币种 3 位）；合法提交 202 → 新任务出现在列表', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/exports']);

    expect(await screen.findByRole('table')).toBeInTheDocument();
    expect(within(table()).getByText('生成中')).toBeInTheDocument();
    expect(within(table()).getByText('失败')).toBeInTheDocument();
    expect(within(table()).getByText('已过期')).toBeInTheDocument();
    expect(within(table()).getByText('已完成')).toBeInTheDocument();
    expect(screen.getByText(/共 4 条/)).toBeInTheDocument();

    // 日期必填
    fireEvent.click(screen.getByRole('button', { name: '创建导出' }));
    expect(await screen.findByText('请选择开始日期和结束日期。')).toBeInTheDocument();

    // 开始 > 结束
    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2026-12-31' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-01' } });
    fireEvent.click(screen.getByRole('button', { name: '创建导出' }));
    expect(await screen.findByText('开始日期不能晚于结束日期。')).toBeInTheDocument();

    // 范围 > 366 天
    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2025-01-01' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-31' } });
    fireEvent.click(screen.getByRole('button', { name: '创建导出' }));
    expect(await screen.findByText('导出时间范围最多 366 天。')).toBeInTheDocument();

    // 币种 3 位字母
    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2026-12-01' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-05' } });
    fireEvent.change(screen.getByLabelText('币种（可选）'), { target: { value: 'us' } });
    fireEvent.click(screen.getByRole('button', { name: '创建导出' }));
    expect(await screen.findByText('币种需为 3 位字母（如 USD）。')).toBeInTheDocument();

    // 合法提交（币种小写 → 大写查询参数）
    fireEvent.change(screen.getByLabelText('币种（可选）'), { target: { value: 'usd' } });
    fireEvent.click(screen.getByRole('button', { name: '创建导出' }));
    expect(await screen.findByText(/导出任务已创建（排队中）/)).toBeInTheDocument();
    expect(await screen.findByText('2026-12-01 ~ 2026-12-05 · USD')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByText(/共 5 条/)).toBeInTheDocument();
    });
    expect(within(table()).getAllByText('排队中').length).toBeGreaterThanOrEqual(1);
  });

  it('下载 CSV（fetch+JWT→Blob）：SUCCEEDED 行下载 → toast 文件名 + 已下载次数+1；409 NOT_READY / EXPIRED 中文', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    renderApp(['/w/ws-1/analytics/exports']);
    await screen.findByRole('table');

    fireEvent.click(screen.getByRole('button', { name: '下载 CSV' }));
    expect(
      await screen.findByText(/已开始下载：overview-trend-2026-12-01_2026-12-30\.csv/),
    ).toBeInTheDocument();
    await waitFor(() => {
      expect(within(table()).getByText(/已下载 1 次/)).toBeInTheDocument();
    });

    // 409 NOT_READY（竞态：列表显示已完成，但下载时尚不可用）
    server.use(
      http.get(`${API_BASE}/workspaces/:ws/analytics/exports/:exportId/download`, () =>
        HttpResponse.json(
          { status: 409, title: 'Conflict', code: 'ANALYTICS_EXPORT_NOT_READY' },
          { status: 409 },
        ),
      ),
    );
    fireEvent.click(screen.getByRole('button', { name: '下载 CSV' }));
    expect(
      (await screen.findAllByText('导出尚未完成，请稍后刷新再试。')).length,
    ).toBeGreaterThanOrEqual(1);

    // 409 EXPIRED
    server.use(
      http.get(`${API_BASE}/workspaces/:ws/analytics/exports/:exportId/download`, () =>
        HttpResponse.json(
          { status: 409, title: 'Conflict', code: 'ANALYTICS_EXPORT_EXPIRED' },
          { status: 409 },
        ),
      ),
    );
    fireEvent.click(screen.getByRole('button', { name: '下载 CSV' }));
    expect(
      (await screen.findAllByText('导出文件已过期（保留 7 天），请重新创建导出。')).length,
    ).toBeGreaterThanOrEqual(1);
  });

  it('刷新状态：RUNNING → SUCCEEDED（出现下载按钮）；状态筛选入 URL 并只显示匹配任务', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    const { router } = renderApp(['/w/ws-1/analytics/exports']);
    await screen.findByRole('table');
    expect(within(table()).getByText('生成中')).toBeInTheDocument();

    // 初始只有 1 个可下载（exp-1）与 1 个刷新状态（exp-2）
    expect(screen.getAllByRole('button', { name: '下载 CSV' })).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: '刷新状态' }));
    await waitFor(() => {
      expect(within(table()).queryByText('生成中')).toBeNull();
    });
    expect(await screen.findAllByRole('button', { name: '下载 CSV' })).toHaveLength(2);

    // 状态筛选 → URL status=FAILED → 仅失败任务
    fireEvent.change(screen.getByLabelText('状态'), { target: { value: 'FAILED' } });
    await waitFor(() => {
      expect(router.state.location.search).toContain('status=FAILED');
    });
    await waitFor(() => {
      expect(screen.getByText(/共 1 条/)).toBeInTheDocument();
    });
    expect(within(table()).getByText(/导出行数超过上限（200000 行）/)).toBeInTheDocument();
    expect(within(table()).queryByText('已完成')).toBeNull();
  });

  it('429 配额/并发超限 → 中文提示；列表为空 → 空态', async () => {
    signInOwner();
    overrideWorkspaceMe('ws-1', permissionsWithout(), ['OWNER']);
    server.use(
      http.post(`${API_BASE}/workspaces/:ws/analytics/exports`, () =>
        HttpResponse.json(
          { status: 429, title: 'Too Many Requests', code: 'ANALYTICS_EXPORT_QUOTA_EXCEEDED' },
          { status: 429 },
        ),
      ),
      http.get(`${API_BASE}/workspaces/:ws/analytics/exports`, () =>
        HttpResponse.json({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      ),
    );
    renderApp(['/w/ws-1/analytics/exports']);

    expect(await screen.findByText('暂无导出任务')).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('开始日期'), { target: { value: '2026-12-01' } });
    fireEvent.change(screen.getByLabelText('结束日期'), { target: { value: '2026-12-05' } });
    fireEvent.click(screen.getByRole('button', { name: '创建导出' }));
    expect(
      await screen.findByText('今日导出配额已用完（或并发导出任务过多），请稍后再试。'),
    ).toBeInTheDocument();
  });
});
