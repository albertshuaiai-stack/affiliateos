import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('4.1/4.2 · 成员与角色（/settings/members）', () => {
  it('OWNER：列表（默认不含已移除）+ 角色/状态中文 + 本人行「离开工作区」+ 含已移除开关', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/members']);
    expect(await screen.findByText('Owner One')).toBeInTheDocument();
    expect(screen.getByText('（我）')).toBeInTheDocument();
    expect(screen.getByText('Admin Two')).toBeInTheDocument();
    expect(screen.getByText('Member Three')).toBeInTheDocument();
    expect(screen.getByText('Paused User')).toBeInTheDocument();
    expect(screen.queryByText('Removed User')).toBeNull();
    // 角色徽标中文
    expect(screen.getByText('所有者')).toBeInTheDocument();
    expect(screen.getAllByText('管理员').length).toBeGreaterThan(0);
    expect(screen.getByText('已暂停')).toBeInTheDocument();
    const ownerRow = screen.getByText('Owner One').closest('tr') as HTMLElement;
    expect(within(ownerRow).getByRole('button', { name: '离开工作区' })).toBeInTheDocument();
    expect(within(ownerRow).queryByRole('button', { name: '移除' })).toBeNull();
    fireEvent.click(screen.getByRole('checkbox', { name: '含已移除成员' }));
    expect(await screen.findByText('Removed User')).toBeInTheDocument();
  });

  it('OWNER：暂停（低影响确认）→ 恢复 → 移除（高影响确认 + 勾选）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/members']);
    expect(await screen.findByText('Admin Two')).toBeInTheDocument();
    const row = screen.getByText('Admin Two').closest('tr') as HTMLElement;

    fireEvent.click(within(row).getByRole('button', { name: '暂停' }));
    const suspendDialog = await screen.findByRole('dialog');
    expect(within(suspendDialog).getByText('暂停该成员？')).toBeInTheDocument();
    expect(within(suspendDialog).queryByRole('checkbox')).toBeNull();
    fireEvent.click(within(suspendDialog).getByRole('button', { name: '暂停' }));
    expect(await screen.findByText('已暂停该成员。')).toBeInTheDocument();
    await waitFor(() => {
      expect(within(row).getByText('已暂停')).toBeInTheDocument();
    });

    fireEvent.click(within(row).getByRole('button', { name: '恢复' }));
    const reactivateDialog = await screen.findByRole('dialog');
    expect(within(reactivateDialog).getByText('恢复该成员？')).toBeInTheDocument();
    fireEvent.click(within(reactivateDialog).getByRole('button', { name: '恢复' }));
    expect(await screen.findByText('已恢复该成员。')).toBeInTheDocument();
    await waitFor(() => {
      expect(within(row).getByText('启用中')).toBeInTheDocument();
    });

    fireEvent.click(within(row).getByRole('button', { name: '移除' }));
    const removeDialog = await screen.findByRole('dialog');
    expect(within(removeDialog).getByText('移除该成员？')).toBeInTheDocument();
    const confirm = within(removeDialog).getByRole('button', { name: '移除' });
    expect(confirm).toBeDisabled();
    fireEvent.click(within(removeDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(confirm);
    expect(await screen.findByText('已移除该成员。')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByText('Admin Two')).toBeNull();
    });
  });

  it('OWNER：角色全量替换（对话框多选）；末位所有者保护 → 409「至少保留一名所有者。」', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/members']);
    expect(await screen.findByText('Member Three')).toBeInTheDocument();
    const memberRow = screen.getByText('Member Three').closest('tr') as HTMLElement;
    fireEvent.click(within(memberRow).getByRole('button', { name: '角色' }));
    const roleDialog = await screen.findByRole('dialog');
    expect(within(roleDialog).getByText('修改角色（全量替换）')).toBeInTheDocument();
    fireEvent.click(within(roleDialog).getByRole('checkbox', { name: '管理员' }));
    fireEvent.click(within(roleDialog).getByRole('button', { name: '保存角色' }));
    expect(await screen.findByText('已更新角色（全量替换）。')).toBeInTheDocument();
    await waitFor(() => {
      expect(within(memberRow).getByText('管理员')).toBeInTheDocument();
    });

    // 末位 OWNER：取消「所有者」→ 保存 → 409 LAST_OWNER_PROTECTION → 中文提示（留在对话框）
    const ownerRow = screen.getByText('Owner One').closest('tr') as HTMLElement;
    fireEvent.click(within(ownerRow).getByRole('button', { name: '角色' }));
    const ownerDialog = await screen.findByRole('dialog');
    fireEvent.click(within(ownerDialog).getByRole('checkbox', { name: '所有者' }));
    fireEvent.click(within(ownerDialog).getByRole('button', { name: '保存角色' }));
    expect(await within(ownerDialog).findByText('至少保留一名所有者。')).toBeInTheDocument();
  });

  it('OWNER：暂停末位所有者被拒 → 对话框内「至少保留一名所有者。」', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/members']);
    expect(await screen.findByText('Owner One')).toBeInTheDocument();
    const ownerRow = screen.getByText('Owner One').closest('tr') as HTMLElement;
    fireEvent.click(within(ownerRow).getByRole('button', { name: '暂停' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: '暂停' }));
    expect(await within(dialog).findByText('至少保留一名所有者。')).toBeInTheDocument();
    expect(within(dialog).getByText('暂停该成员？')).toBeInTheDocument();
  });

  it('MEMBER（无 members:read）：直访 → 403 页面', async () => {
    signInOwner();
    renderApp(['/w/ws-2/settings/members']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
