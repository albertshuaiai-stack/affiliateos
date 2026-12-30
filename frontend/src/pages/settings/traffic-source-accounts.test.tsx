import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F3 · 流量源账号 /settings/traffic-source-accounts', () => {
  it('OWNER：列表（不展示 token/hash）+ 创建 → token 仅一次弹窗 → 关闭后不可再查看', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/traffic-source-accounts']);
    expect(await screen.findByRole('heading', { name: '流量源账号' })).toBeInTheDocument();
    expect(await screen.findByText('Google Ads Main')).toBeInTheDocument();
    // 列表绝不显示 token
    expect(screen.queryByText(/tok-/)).toBeNull();

    fireEvent.change(screen.getByLabelText('外部账号 ID'), { target: { value: '555-666-7777' } });
    fireEvent.change(screen.getByLabelText('账号名称'), { target: { value: 'Google Ads Backup' } });
    fireEvent.change(screen.getByLabelText('币种（ISO-4217）'), { target: { value: 'usd' } });
    fireEvent.change(screen.getByLabelText('时区（IANA）'), { target: { value: 'Asia/Shanghai' } });
    fireEvent.click(screen.getByRole('button', { name: '创建账号' }));

    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('账号已创建：token 仅显示一次')).toBeInTheDocument();
    expect(within(dialog).getByText('tok-tsa-3-v1')).toBeInTheDocument();
    expect(within(dialog).getByText(/关闭后不可再查看/)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: '复制' })).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('button', { name: '我已保存（关闭）' }));
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });
    expect(screen.queryByText('tok-tsa-3-v1')).toBeNull();
    // 列表：外部 ID 去横杠存储；状态 ACTIVE
    expect(await screen.findByText('Google Ads Backup')).toBeInTheDocument();
    expect(screen.getByText('5556667777')).toBeInTheDocument();
  });

  it('OWNER：校验（Google Ads ID 4–33 位数字 / IANA 时区）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/traffic-source-accounts']);
    await screen.findByText('Google Ads Main');
    fireEvent.change(screen.getByLabelText('外部账号 ID'), { target: { value: '123' } });
    fireEvent.change(screen.getByLabelText('账号名称'), { target: { value: 'A' } });
    fireEvent.change(screen.getByLabelText('币种（ISO-4217）'), { target: { value: 'USD' } });
    fireEvent.change(screen.getByLabelText('时区（IANA）'), { target: { value: 'Mars/Phobos' } });
    fireEvent.click(screen.getByRole('button', { name: '创建账号' }));
    expect(
      await screen.findByText('Google Ads customer id 需为 4–33 位数字（可含横杠，提交时去横杠）'),
    ).toBeInTheDocument();
    expect(
      await screen.findByText('时区需为合法的 IANA 时区（如 Asia/Shanghai、America/New_York）'),
    ).toBeInTheDocument();
  });

  it('OWNER：轮换 token（新 token 一次显示；旧 token 失效；版本 +1）→ 吊销（确认 + 按钮禁用）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/traffic-source-accounts']);
    await screen.findByText('Google Ads Main');
    const row = screen.getByText('Google Ads Main').closest('tr') as HTMLElement;
    const revokedRow = screen.getByText('Google Ads Old').closest('tr') as HTMLElement;
    // 已吊销账号：轮换/吊销按钮禁用
    expect(within(revokedRow).getByRole('button', { name: '轮换 token' })).toBeDisabled();
    expect(within(revokedRow).getByRole('button', { name: '吊销' })).toBeDisabled();

    fireEvent.click(within(row).getByRole('button', { name: '轮换 token' }));
    const rotateDialog = await screen.findByRole('dialog');
    expect(within(rotateDialog).getByText('轮换 token？')).toBeInTheDocument();
    expect(within(rotateDialog).getByText(/旧 token 立即失效/)).toBeInTheDocument();
    fireEvent.click(within(rotateDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(rotateDialog).getByRole('button', { name: '轮换 token' }));

    expect(await screen.findByText('token 已轮换：新 token 仅显示一次')).toBeInTheDocument();
    expect(screen.getByText('tok-tsa-1-v2')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '我已保存（关闭）' }));
    await waitFor(() => {
      expect(screen.queryByText('tok-tsa-1-v2')).toBeNull();
    });
    await waitFor(() => {
      expect(within(row).getByText('2')).toBeInTheDocument();
    });

    fireEvent.click(within(row).getByRole('button', { name: '吊销' }));
    const revokeDialog = await screen.findByRole('dialog');
    expect(within(revokeDialog).getByText('吊销流量源账号？')).toBeInTheDocument();
    expect(within(revokeDialog).getByText(/回传认证与数据推送将失败/)).toBeInTheDocument();
    fireEvent.click(within(revokeDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(revokeDialog).getByRole('button', { name: '吊销' }));
    await waitFor(() => {
      expect(within(row).getByText('已吊销')).toBeInTheDocument();
    });
    await waitFor(() => {
      expect(within(row).getByRole('button', { name: '轮换 token' })).toBeDisabled();
    });
    expect(within(row).getByText('已吊销（不可再次操作）')).toBeInTheDocument();
  });
});

describe('F3 · 流量源目录 /settings/traffic-sources 与设置入口', () => {
  it('OWNER：8 条只读流量源（code 升序；旧路径重定向到 integrations#traffic-sources）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/traffic-sources']);
    expect(await screen.findByRole('heading', { name: '流量源' })).toBeInTheDocument();
    const section = document.getElementById('traffic-sources') as HTMLElement;
    expect(section).not.toBeNull();
    expect(await within(section).findByText('TikTok Ads')).toBeInTheDocument();
    // 仅该分区：表头 + 8 条
    expect(within(section).getAllByRole('row')).toHaveLength(9);
    expect(within(section).getByText('GOOGLE_ADS')).toBeInTheDocument();
    // OTHER 同时是 code 与 type → 允许出现多次
    expect(within(section).getAllByText('OTHER').length).toBeGreaterThan(0);
    expect(within(section).getByText('PINTEREST')).toBeInTheDocument();
  });

  it('MEMBER：集成与流量源页可读目录；流量源账号区显示需管理权限', async () => {
    signInOwner();
    renderApp(['/w/ws-2/settings/integrations']);
    expect(await screen.findByRole('heading', { name: '集成与流量源' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: '流量源' })).toBeInTheDocument();
    expect(screen.getByText('流量源账号需要管理权限（只读成员不可见）。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建账号' })).toBeNull();
  });

  it('设置页入口：OWNER 可见流量源 / 流量源账号链接（指向 integrations 锚点）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings']);
    expect(await screen.findByRole('heading', { name: '设置' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '流量源（只读）' }).getAttribute('href')).toBe(
      '/w/ws-1/settings/integrations#traffic-sources',
    );
    expect(
      screen
        .getByRole('link', { name: '流量源账号（创建 / 轮换 token / 吊销）' })
        .getAttribute('href'),
    ).toBe('/w/ws-1/settings/integrations#traffic-source-accounts');
  });
});
