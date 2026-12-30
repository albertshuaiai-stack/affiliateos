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
  it('OWNER：显示三源数据新鲜度 + 刷新记录 + 指标卡占位 + 显示设置（可编辑）', async () => {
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

    // 指标卡仍为占位（不展示数字）
    expect(screen.getByText('指标卡稍后开放')).toBeInTheDocument();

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
