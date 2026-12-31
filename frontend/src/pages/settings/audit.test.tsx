import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('4.12 · 审计日志（/settings/audit，audit:read）', () => {
  it('OWNER：列表（成功/失败）+ 详情展开（附加信息 JSON / IP）+ 过滤（动作 / 结果）', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/settings/audit']);
    expect(await screen.findByText('workspace.member.roles_updated')).toBeInTheDocument();
    expect(screen.getByText('workspace.invitation.created')).toBeInTheDocument();
    expect(screen.getByText('auth.login.failed')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getAllByRole('row')).toHaveLength(4);
    });
    expect(screen.getAllByText('成功').length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText('失败').length).toBeGreaterThanOrEqual(1);

    // 详情展开：metadata 只读 JSON + IP
    const row = screen.getByText('auth.login.failed').closest('tr') as HTMLElement;
    fireEvent.click(within(row).getByRole('button', { name: '查看详情' }));
    expect(await screen.findByText(/"reason": "bad_credentials"/)).toBeInTheDocument();
    expect(screen.getByText('203.0.113.9')).toBeInTheDocument();
    expect(screen.getByText('操作详情')).toBeInTheDocument();

    // 过滤：动作
    fireEvent.change(screen.getByLabelText('按动作筛选'), {
      target: { value: 'workspace.invitation.created' },
    });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('action=workspace.invitation.created');
    });
    await waitFor(() => {
      expect(screen.queryByText('workspace.member.roles_updated')).toBeNull();
    });
    expect(screen.getByText('workspace.invitation.created')).toBeInTheDocument();

    // 清除 → 过滤结果 FAILURE
    fireEvent.click(screen.getByRole('button', { name: '清除筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('action=');
    });
    await screen.findByText('workspace.member.roles_updated');
    fireEvent.change(screen.getByLabelText('按结果筛选'), { target: { value: 'FAILURE' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(screen.queryByText('workspace.member.roles_updated')).toBeNull();
    });
    expect(screen.getByText('auth.login.failed')).toBeInTheDocument();
  });

  it('OWNER：无匹配 → 空态（清除筛选）', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/settings/audit?action=no.such.action']);
    expect(await screen.findByText('没有匹配的审计记录')).toBeInTheDocument();
    // 筛选栏与空态各有一个「清除筛选」
    fireEvent.click(screen.getAllByRole('button', { name: '清除筛选' })[0]);
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('action=');
    });
    expect(await screen.findByText('workspace.member.roles_updated')).toBeInTheDocument();
  });

  it('MEMBER（无 audit:read）：直访 → 403 页面', async () => {
    signInOwner();
    renderApp(['/w/ws-2/settings/audit']);
    expect(await screen.findByRole('heading', { name: '无权限访问' })).toBeInTheDocument();
  });
});
