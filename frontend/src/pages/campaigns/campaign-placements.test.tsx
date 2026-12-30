import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F3 · Placements Tab', () => {
  it('OWNER：列表 + 创建（重名 409）+ 行内编辑（改名/状态 PAUSED）+ 归档确认', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/placements']);
    expect(await screen.findByText('Google Search US')).toBeInTheDocument();
    await screen.findByRole('option', { name: 'GOOGLE_ADS · Google Ads' });

    // 创建
    fireEvent.change(screen.getByLabelText('流量源'), { target: { value: 'ts-1' } });
    fireEvent.change(screen.getByLabelText('Placement 名称'), { target: { value: 'Bing Feed' } });
    fireEvent.change(screen.getByLabelText('Placement 类型'), { target: { value: 'FEED' } });
    fireEvent.change(screen.getByLabelText('Country（可选）'), { target: { value: 'us' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Placement' }));
    expect(await screen.findByText('已创建 Placement。')).toBeInTheDocument();
    expect(await screen.findByText('Bing Feed')).toBeInTheDocument();
    const createdRow = screen.getByText('Bing Feed').closest('tr') as HTMLElement;
    expect(within(createdRow).getByText('FEED')).toBeInTheDocument();

    // 重名 409 DATA_CONFLICT
    fireEvent.change(screen.getByLabelText('流量源'), { target: { value: 'ts-1' } });
    fireEvent.change(screen.getByLabelText('Placement 名称'), {
      target: { value: 'Google Search US' },
    });
    fireEvent.change(screen.getByLabelText('Placement 类型'), { target: { value: 'SEARCH' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Placement' }));
    expect(await screen.findByText('名称已存在于本 Campaign，请修改后重试')).toBeInTheDocument();

    // 行内编辑：改名 + 状态 PAUSED（编辑行是独立一行，标签在页面范围内唯一）
    const row = screen.getByText('Bing Feed').closest('tr') as HTMLElement;
    fireEvent.click(within(row).getByRole('button', { name: '编辑' }));
    fireEvent.change(screen.getByLabelText('Placement 名称（编辑）'), {
      target: { value: 'Bing Feed 2' },
    });
    fireEvent.change(screen.getByLabelText('状态（编辑）'), { target: { value: 'PAUSED' } });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    expect(await screen.findByText('Bing Feed 2')).toBeInTheDocument();
    await waitFor(() => {
      expect(within(row).getByText('已暂停')).toBeInTheDocument();
    });

    // 归档（确认对话框）
    const row1 = screen.getByText('Google Search US').closest('tr') as HTMLElement;
    fireEvent.click(within(row1).getByRole('button', { name: '归档' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('归档 Placement？')).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(within(row1).getByText('已归档（不可恢复）')).toBeInTheDocument();
    });
    expect(screen.getByText('已归档 Placement（不可恢复）。')).toBeInTheDocument();
  });

  it('MEMBER（只读）：无创建表单/编辑/归档按钮', async () => {
    signInOwner();
    renderApp(['/w/ws-2/campaigns/camp-1/placements']);
    expect(await screen.findByText('Google Search US')).toBeInTheDocument();
    expect(screen.getByText('只读：你没有修改权限，不能新建/修改 Placement。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建 Placement' })).toBeNull();
    expect(screen.queryByRole('button', { name: '编辑' })).toBeNull();
    expect(screen.queryByRole('button', { name: '归档' })).toBeNull();
  });
});
