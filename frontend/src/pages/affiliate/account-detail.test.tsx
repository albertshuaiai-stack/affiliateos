import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { overrideWorkspaceMe, permissionsWithout, signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F2 · 平台账号详情 / 凭证', () => {
  it('OWNER：编辑保存（改名后标题更新）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/accounts/acc-1']);
    expect(await screen.findByRole('heading', { name: 'bonus-main' })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('账号名称'), { target: { value: 'bonus-main-2' } });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    expect(await screen.findByText('已保存。')).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'bonus-main-2' })).toBeInTheDocument();
  });

  it('OWNER：凭证写-only（保存后清空输入、不回显）+ 删除需确认', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/accounts/acc-1']);
    await screen.findByRole('heading', { name: '凭证（仅所有者可见/可写）' });
    expect(screen.getAllByText('已配置').length).toBeGreaterThan(0);

    const secret = 'super-secret-value-123';
    fireEvent.change(screen.getByLabelText('凭证字段名 1'), { target: { value: 'apiKey' } });
    fireEvent.change(screen.getByLabelText('凭证值 1'), { target: { value: secret } });
    fireEvent.click(screen.getByRole('button', { name: '保存凭证' }));

    expect(await screen.findByText(/凭证已保存（版本 v2/)).toBeInTheDocument();
    expect((screen.getByLabelText('凭证值 1') as HTMLInputElement).value).toBe('');
    expect((screen.getByLabelText('凭证字段名 1') as HTMLInputElement).value).toBe('');
    expect(document.body.textContent ?? '').not.toContain(secret);

    // 删除（危险确认）：卡片按钮 → 对话框内确认
    fireEvent.click(screen.getByRole('button', { name: '删除凭证' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('删除凭证？')).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '删除凭证' }));

    await waitFor(() => {
      expect(screen.getAllByText('未配置').length).toBeGreaterThan(0);
    });
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });
    expect(screen.queryByRole('button', { name: '删除凭证' })).toBeNull();
  });

  it('无 credentials_manage（如 ADMIN）：不渲染凭证卡片；仍可编辑', async () => {
    overrideWorkspaceMe('ws-1', permissionsWithout('affiliate:credentials_manage'), ['ADMIN']);
    signInOwner();
    renderApp(['/w/ws-1/affiliate/accounts/acc-1']);
    expect(await screen.findByRole('heading', { name: 'bonus-main' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: '凭证（仅所有者可见/可写）' })).toBeNull();
    expect(screen.queryByRole('button', { name: '保存凭证' })).toBeNull();
    expect(screen.getByRole('button', { name: '保存' })).toBeInTheDocument();
  });

  it('MEMBER：只读（编辑表单与凭证卡片均不渲染）', async () => {
    signInOwner();
    renderApp(['/w/ws-2/affiliate/accounts/acc-1']);
    expect(await screen.findByRole('heading', { name: 'bonus-main' })).toBeInTheDocument();
    expect(screen.getByText('只读：你没有修改权限，不能编辑该账号。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '保存' })).toBeNull();
    expect(screen.queryByRole('heading', { name: '凭证（仅所有者可见/可写）' })).toBeNull();
  });
});
