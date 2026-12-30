import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F3 · Tracking Links Tab', () => {
  it('OWNER：列表 + 短链 fast-path 链接 + host 校验错误 → 创建成功展示 shortPath/finalUrl', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/tracking-links']);
    expect(await screen.findByText('AbCd234567')).toBeInTheDocument();
    expect(screen.getByText('/api/v1/t/AbCd234567')).toBeInTheDocument();
    // 只有启用中的行提供「打开短链」（禁用/归档后短链失效）
    const openLinks = screen.getAllByRole('link', { name: '打开短链' });
    expect(openLinks).toHaveLength(1);
    expect(openLinks[0].getAttribute('href')).toBe('/api/v1/t/AbCd234567');

    // host 不在 offer 的 landing/tracking 域名 → 前端校验拦截
    fireEvent.change(screen.getByLabelText('Destination URL'), {
      target: { value: 'https://evil.com/landing' },
    });
    fireEvent.click(screen.getByRole('button', { name: '创建 Tracking Link' }));
    expect(
      await screen.findByText(
        'Destination URL 的 host 必须属于该 Offer 的 landing_url / tracking_url 域名',
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText('/api/v1/t/Camp000003')).toBeNull();

    // 合法创建（含已有 utm_source，不覆盖同名参数；追加 utm_medium）
    fireEvent.change(screen.getByLabelText('Destination URL'), {
      target: { value: 'https://bonusarrive.com/us?utm_source=existing' },
    });
    fireEvent.change(screen.getByLabelText('utm_source（可选）'), { target: { value: 'google' } });
    fireEvent.change(screen.getByLabelText('utm_medium（可选）'), { target: { value: 'cpc' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Tracking Link' }));

    expect(await screen.findByText('Tracking Link 已创建。')).toBeInTheDocument();
    expect((await screen.findAllByText('/api/v1/t/Camp000003')).length).toBeGreaterThan(0);
    expect(
      (await screen.findAllByText('https://bonusarrive.com/us?utm_source=existing&utm_medium=cpc'))
        .length,
    ).toBeGreaterThan(0);
    // 短链结果卡提供复制短链 / 复制 finalUrl / 打开短链
    expect(screen.getByRole('button', { name: '复制短链' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '打开短链（新窗口）' })).toBeInTheDocument();
    expect(screen.getByText(/短链由当前站点域名 \+ shortPath 组成/)).toBeInTheDocument();
  });

  it('OWNER：禁用 → 启用 → 归档（确认对话框）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/tracking-links']);
    await screen.findByText('AbCd234567');
    const row = screen.getByText('AbCd234567').closest('tr') as HTMLElement;

    fireEvent.click(within(row).getByRole('button', { name: '禁用' }));
    await waitFor(() => {
      expect(within(row).getByText('已停用')).toBeInTheDocument();
    });
    expect(within(row).queryByRole('link', { name: '打开短链' })).toBeNull();

    fireEvent.click(within(row).getByRole('button', { name: '启用' }));
    await waitFor(() => {
      expect(within(row).getByText('启用中')).toBeInTheDocument();
    });

    fireEvent.click(within(row).getByRole('button', { name: '归档' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('归档 Tracking Link？')).toBeInTheDocument();
    expect(within(dialog).getByText(/归档后不可恢复/)).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(within(row).getByText('已归档（不可恢复）')).toBeInTheDocument();
    });
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('OWNER：行内编辑（destination 修改后 finalUrl 重算）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/tracking-links']);
    await screen.findByText('AbCd234567');
    const row = screen.getByText('AbCd234567').closest('tr') as HTMLElement;
    fireEvent.click(within(row).getByRole('button', { name: '编辑' }));
    fireEvent.change(screen.getByLabelText('Destination URL（编辑）'), {
      target: { value: 'https://bonusarrive.com/new-landing' },
    });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    await waitFor(() => {
      expect(screen.getByText('https://bonusarrive.com/new-landing')).toBeInTheDocument();
    });
    expect(
      screen.getByText(
        'https://bonusarrive.com/new-landing?utm_source=google&utm_medium=cpc&utm_campaign=us',
      ),
    ).toBeInTheDocument();
  });

  it('MEMBER（只读）：无创建表单/行内操作按钮', async () => {
    signInOwner();
    renderApp(['/w/ws-2/campaigns/camp-1/tracking-links']);
    expect(await screen.findByText('AbCd234567')).toBeInTheDocument();
    expect(
      screen.getByText('只读：你没有修改权限，不能新建/修改 Tracking Link。'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建 Tracking Link' })).toBeNull();
    expect(screen.queryByRole('button', { name: '归档' })).toBeNull();
    expect(screen.queryByRole('button', { name: '编辑' })).toBeNull();
  });
});
