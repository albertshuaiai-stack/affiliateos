import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { overrideWorkspaceMe, permissionsWithout, signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F2 · 平台目录 /affiliate/networks', () => {
  it('展示平台目录（只读），状态筛选写入 URL 并过滤', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/affiliate/networks']);
    expect(await screen.findByRole('heading', { name: '平台目录' })).toBeInTheDocument();
    expect(await screen.findByText('BONUSARRIVE')).toBeInTheDocument();
    expect(screen.getByText('PartnerBoost')).toBeInTheDocument();
    // 子导航（Affiliate tabs）与 AppShell 主导航
    expect(screen.getByRole('link', { name: 'Affiliate' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '平台账号' })).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('按状态筛选'), { target: { value: 'ARCHIVED' } });
    await waitFor(() => {
      expect(router.state.location.search).toContain('status=ARCHIVED');
    });
    await waitFor(() => {
      expect(screen.queryByText('BONUSARRIVE')).toBeNull();
    });
    expect(screen.getByText('PartnerBoost')).toBeInTheDocument();
  });
});

describe('F2 · 平台账号 /affiliate/accounts', () => {
  it('OWNER：列表展示凭证状态（credentials_manage），可创建账号并出现在列表', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/accounts']);
    expect(await screen.findByRole('heading', { name: '平台账号' })).toBeInTheDocument();
    expect(await screen.findByText('bonus-main')).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: '凭证' })).toBeInTheDocument();
    expect(screen.getByText('已配置')).toBeInTheDocument();
    expect(screen.getByText('未配置')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '新建账号' }));
    fireEvent.change(screen.getByLabelText('平台'), { target: { value: 'net-1' } });
    fireEvent.change(screen.getByLabelText('账号名称'), { target: { value: 'new-account' } });
    fireEvent.change(screen.getByLabelText('外部账号 ID（可选）'), {
      target: { value: '999' },
    });
    fireEvent.click(screen.getByRole('button', { name: '创建账号' }));

    expect(await screen.findByText('new-account')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建账号' })).toBeNull();
    expect(screen.getByRole('button', { name: '新建账号' })).toBeInTheDocument();
  });

  it('MEMBER（affiliate:read 只读）：无新建按钮、无凭证列', async () => {
    signInOwner();
    renderApp(['/w/ws-2/affiliate/accounts']);
    expect(await screen.findByRole('heading', { name: '平台账号' })).toBeInTheDocument();
    expect(await screen.findByText('bonus-main')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '新建账号' })).toBeNull();
    expect(screen.queryByRole('columnheader', { name: '凭证' })).toBeNull();
    expect(screen.queryByText('已配置')).toBeNull();
  });

  it('有 affiliate:manage 但无 affiliate:credentials_manage（如 ADMIN）：可新建、但无凭证列', async () => {
    overrideWorkspaceMe('ws-1', permissionsWithout('affiliate:credentials_manage'), ['ADMIN']);
    signInOwner();
    renderApp(['/w/ws-1/affiliate/accounts']);
    expect(await screen.findByText('bonus-main')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '新建账号' })).toBeInTheDocument();
    expect(screen.queryByRole('columnheader', { name: '凭证' })).toBeNull();
    expect(screen.queryByText('已配置')).toBeNull();
  });

  it('筛选（平台/状态）与清除筛选走 URL', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/affiliate/accounts']);
    await screen.findByText('bonus-main');

    fireEvent.change(screen.getByLabelText('按状态筛选'), { target: { value: 'DISABLED' } });
    await waitFor(() => {
      expect(router.state.location.search).toContain('status=DISABLED');
    });
    await waitFor(() => {
      expect(screen.queryByText('bonus-main')).toBeNull();
    });
    expect(screen.getByText('yeah-main')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '清除筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toBe('');
    });
    expect(await screen.findByText('bonus-main')).toBeInTheDocument();
  });
});
