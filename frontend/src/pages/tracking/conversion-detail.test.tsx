import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F4 · 转化详情（/tracking/conversions/:id）', () => {
  it('OWNER：基本信息 + 当前归因 + 状态历史 + 重新归因（确认 → 结果提示）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/tracking/conversions/cv-1']);
    expect(await screen.findByRole('heading', { name: '转化 EXT-1001' })).toBeInTheDocument();
    expect(screen.getByText('ORD-1001')).toBeInTheDocument();
    expect(screen.getByText('2026-12-29')).toBeInTheDocument();
    expect(screen.getByText('v1（当前）')).toBeInTheDocument();
    // 「点击级」同时出现在基本信息与当前归因 → 允许多个
    expect(screen.getAllByText('点击级').length).toBeGreaterThan(0);
    expect(screen.getByText('已归因')).toBeInTheDocument();
    // 技术信息折叠内仍可查询到原始 subid
    expect(screen.getByText(/camp-2\|ag-2\|click-abc/)).toBeInTheDocument();
    expect(screen.getByText('first_seen')).toBeInTheDocument();
    expect(screen.getByText('evt-1')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '重新归因' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('重新归因？')).toBeInTheDocument();
    expect(within(dialog).getByText(/不会修改回传数据本身/)).toBeInTheDocument();
    // 低影响动作：无「我已了解后果」勾选
    expect(within(dialog).queryByRole('checkbox')).toBeNull();
    fireEvent.click(within(dialog).getByRole('button', { name: '重新归因' }));
    expect(await screen.findByText('重新归因完成：尝试 1，匹配 1，未匹配 0。')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });
  });

  it('UNMATCHED：无当前归因 → 空态说明', async () => {
    signInOwner();
    renderApp(['/w/ws-1/tracking/conversions/cv-3']);
    expect(await screen.findByRole('heading', { name: '转化 EXT-1003' })).toBeInTheDocument();
    expect(screen.getByText(/暂无归因记录/)).toBeInTheDocument();
    expect(screen.getAllByText('未匹配').length).toBeGreaterThan(0);
    expect(screen.getAllByText('无归因').length).toBeGreaterThan(0);
  });

  it('404：转化不存在 → MissingResource（不泄露存在性）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/tracking/conversions/cv-999']);
    expect(
      await screen.findByRole('heading', { name: '转化不存在或已无权访问' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '返回转化列表' })).toBeInTheDocument();
  });

  it('MEMBER（无 tracking:read）：直访详情 → 403 页面', async () => {
    signInOwner();
    renderApp(['/w/ws-2/tracking/conversions/cv-1']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
