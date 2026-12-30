import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F4 · Webhook 令牌（/settings/webhook-tokens → integrations#webhook-tokens）', () => {
  it('OWNER：旧路径重定向 + 创建令牌（确认 + 勾选 → 一次性弹窗）→ 轮换 → 吊销（确认 + 勾选）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings/webhook-tokens']);
    expect(await screen.findByRole('heading', { name: '集成与流量源' })).toBeInTheDocument();
    expect(
      await screen.findByRole('heading', { name: 'Webhook 令牌（回调地址）' }),
    ).toBeInTheDocument();
    await screen.findByRole('option', { name: 'bonus-main（BONUSARRIVE）' });

    // 创建令牌：高影响确认（勾选后才能确认）
    fireEvent.click(screen.getByRole('button', { name: '创建 / 轮换令牌' }));
    const createDialog = await screen.findByRole('dialog');
    expect(within(createDialog).getByText('创建 / 轮换 Webhook 令牌？')).toBeInTheDocument();
    expect(within(createDialog).getByRole('button', { name: '生成令牌' })).toBeDisabled();
    fireEvent.click(within(createDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(createDialog).getByRole('button', { name: '生成令牌' }));

    // 等一次性弹窗（确认框可能尚未卸载，先按标题定位再取 dialog 容器）
    const secretTitle = await screen.findByText('Webhook 令牌已生成（仅显示一次）');
    const secretDialog = secretTitle.closest('[role="dialog"]') as HTMLElement;
    expect(secretDialog).not.toBeNull();
    expect(within(secretDialog).getByText('wht-acc-1-v1')).toBeInTheDocument();
    expect(
      within(secretDialog).getByText(
        /回调地址（需复制到联盟后台）：http:\/\/localhost:3000\/api\/v1\/webhooks\/affiliate\/bonusarrive\/wht-acc-1-v1/,
      ),
    ).toBeInTheDocument();
    expect(within(secretDialog).getByText(/仅显示一次，关闭后不可再查看/)).toBeInTheDocument();
    fireEvent.click(within(secretDialog).getByRole('button', { name: '我已保存（关闭）' }));
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });

    // 轮换：版本 +1
    fireEvent.click(screen.getByRole('button', { name: '创建 / 轮换令牌' }));
    const rotateDialog = await screen.findByRole('dialog');
    fireEvent.click(within(rotateDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(rotateDialog).getByRole('button', { name: '生成令牌' }));
    expect(await screen.findByText('wht-acc-1-v2')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '我已保存（关闭）' }));
    await waitFor(() => {
      expect(screen.queryByText('wht-acc-1-v2')).toBeNull();
    });

    // 吊销：确认 + 勾选
    fireEvent.click(screen.getByRole('button', { name: '吊销令牌' }));
    const revokeDialog = await screen.findByRole('dialog');
    expect(within(revokeDialog).getByText('吊销 Webhook 令牌？')).toBeInTheDocument();
    expect(within(revokeDialog).getByText(/回传将被拒绝/)).toBeInTheDocument();
    fireEvent.click(within(revokeDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(revokeDialog).getByRole('button', { name: '吊销令牌' }));
    expect(await screen.findByText('已吊销令牌（该账号回调地址立即失效）。')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });
  });

  it('MEMBER（无 tracking:manage）：集成页可见目录，Webhook 区显示需管理权限且无按钮', async () => {
    signInOwner();
    renderApp(['/w/ws-2/settings/integrations']);
    expect(await screen.findByRole('heading', { name: '集成与流量源' })).toBeInTheDocument();
    expect(
      await screen.findByText(
        'Webhook 令牌仅对有管理权限的管理员开放（需要 tracking:manage 权限）。',
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建 / 轮换令牌' })).toBeNull();
    expect(screen.queryByRole('button', { name: '吊销令牌' })).toBeNull();
  });

  it('设置页入口：OWNER 子导航含「集成与流量源」（webhook 区在其 #webhook-tokens）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/settings']);
    expect(await screen.findByRole('heading', { name: '设置' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: '我的资料' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '集成与流量源' }).getAttribute('href')).toBe(
      '/w/ws-1/settings/integrations',
    );
  });
});
