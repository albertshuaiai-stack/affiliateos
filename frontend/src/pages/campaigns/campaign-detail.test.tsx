import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { signInOwner } from '@/test/affiliate';
import { API_BASE } from '@/test/msw/handlers';
import { server } from '@/test/msw/server';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F3 · Campaign 详情（概览 / 状态动作）', () => {
  it('OWNER：概览只读字段 + 编辑保存（无变更时保存按钮禁用）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1']);
    expect(await screen.findByRole('heading', { name: 'US Cashback DRAFT' })).toBeInTheDocument();
    expect(screen.getByText('草稿')).toBeInTheDocument();
    // 草稿无直接启用按钮
    expect(screen.queryByRole('button', { name: '启用' })).toBeNull();
    expect(
      screen.getByText(/草稿状态的 Campaign 需 Launch Task 成功后才会启用/),
    ).toBeInTheDocument();
    // 子导航 Tab（?tab= 入 URL 的查询参数型）
    expect(screen.getByRole('link', { name: '广告组' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '投放任务（Launch Tasks）' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '追踪链接' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '版位' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '映射' })).toBeInTheDocument();
    // 基本信息
    expect(screen.getByText('q1, us')).toBeInTheDocument();
    expect(screen.getByText('50 USD')).toBeInTheDocument();

    // 无变更时保存按钮禁用
    const saveButton = screen.getByRole('button', { name: '保存' });
    expect(saveButton).toBeDisabled();
    expect(screen.getByText('无变更')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Campaign 名称'), { target: { value: 'Spring DRAFT' } });
    fireEvent.change(screen.getByLabelText('标签（整包替换；逗号/空格分隔，最多 20 个）'), {
      target: { value: 'Q1, de' },
    });
    fireEvent.click(saveButton);

    expect(await screen.findByText('已保存。')).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'Spring DRAFT' })).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByText('q1, de')).toBeInTheDocument();
    });
  });

  it('OWNER：状态动作 暂停 → 归档（确认对话框 + 终态只读）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-2']);
    expect(await screen.findByRole('heading', { name: 'US Cashback ACTIVE' })).toBeInTheDocument();
    expect(screen.getByText('启用中')).toBeInTheDocument();
    // ACTIVE：暂停/完成/归档，无恢复
    expect(screen.queryByRole('button', { name: '恢复' })).toBeNull();
    expect(screen.getByRole('button', { name: '暂停' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '暂停' }));
    const pauseDialog = await screen.findByRole('dialog');
    expect(within(pauseDialog).getByText('暂停 Campaign？')).toBeInTheDocument();
    fireEvent.click(within(pauseDialog).getByRole('button', { name: '暂停' }));
    await waitFor(() => {
      expect(screen.getByText('已暂停')).toBeInTheDocument();
    });
    expect(await screen.findByText('已暂停。')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '恢复' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '归档' }));
    const archiveDialog = await screen.findByRole('dialog');
    expect(within(archiveDialog).getByText('归档 Campaign？')).toBeInTheDocument();
    expect(within(archiveDialog).getByText(/归档后保留历史归因记录/)).toBeInTheDocument();
    // 高影响动作：未勾选「我已了解后果」时确认按钮禁用
    expect(within(archiveDialog).getByRole('button', { name: '归档' })).toBeDisabled();
    fireEvent.click(within(archiveDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(archiveDialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(screen.getByText('已归档')).toBeInTheDocument();
    });
    expect(await screen.findByText('已归档。')).toBeInTheDocument();
    // 归档后：无状态动作、编辑表单不可用
    expect(screen.queryByRole('button', { name: '归档' })).toBeNull();
    expect(screen.queryByRole('button', { name: '保存' })).toBeNull();
    expect(screen.getByText('当前状态无可用操作')).toBeInTheDocument();
    expect(
      screen.getByText(/当前状态（已归档）不可编辑：仅草稿 \/ 启用中 \/ 已暂停可编辑/),
    ).toBeInTheDocument();
  });

  it('404：Campaign 不存在 → MissingResource（不泄露存在性）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-999']);
    expect(
      await screen.findByRole('heading', { name: 'Campaign 不存在或已无权访问' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '返回 Campaigns' })).toBeInTheDocument();
  });

  it('MEMBER（只读）：无状态动作与编辑表单', async () => {
    signInOwner();
    renderApp(['/w/ws-2/campaigns/camp-1']);
    expect(await screen.findByRole('heading', { name: 'US Cashback DRAFT' })).toBeInTheDocument();
    expect(screen.getByText('只读：你没有修改权限。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '归档' })).toBeNull();
    expect(screen.queryByRole('button', { name: '保存' })).toBeNull();
    expect(screen.getByText('只读：你没有修改权限，不能编辑该 Campaign。')).toBeInTheDocument();
  });
});

describe('F3 · Ad Groups Tab', () => {
  it('OWNER：创建 / 重名 409 / 行内编辑改名 + 状态归档', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/ad-groups']);
    expect(await screen.findByText('Main')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('新 Ad Group 名称'), { target: { value: 'Brand2' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Ad Group' }));
    expect(await screen.findByText('Brand2')).toBeInTheDocument();
    expect(screen.getByText('已创建 Ad Group。')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('新 Ad Group 名称'), { target: { value: 'Main' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Ad Group' }));
    expect(await screen.findByText('名称已存在于本 Campaign，请修改后重试')).toBeInTheDocument();

    const row = screen.getByText('Brand2').closest('tr') as HTMLElement;
    fireEvent.click(within(row).getByRole('button', { name: '编辑' }));
    fireEvent.change(within(row).getByLabelText('名称'), { target: { value: 'Brand Three' } });
    fireEvent.change(within(row).getByLabelText('状态'), { target: { value: 'ARCHIVED' } });
    fireEvent.click(within(row).getByRole('button', { name: '保存' }));
    // 归档 Ad Group 须经确认框 + 勾选「我已了解后果」
    const archiveDialog = await screen.findByRole('dialog');
    expect(within(archiveDialog).getByText('归档 Ad Group？')).toBeInTheDocument();
    expect(within(archiveDialog).getByRole('button', { name: '归档' })).toBeDisabled();
    fireEvent.click(within(archiveDialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(archiveDialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(screen.getByText('Brand Three')).toBeInTheDocument();
    });
    await waitFor(() => {
      expect(within(row).getByText('已归档（不可恢复）')).toBeInTheDocument();
    });

    // DRAFT 行：只能改名为 ARCHIVED（无 ACTIVE 直接激活）
    const mainRow = screen.getByText('Main').closest('tr') as HTMLElement;
    fireEvent.click(within(mainRow).getByRole('button', { name: '编辑' }));
    expect(within(mainRow).getByRole('option', { name: '已归档' })).toBeInTheDocument();
    expect(within(mainRow).queryByRole('option', { name: '启用中' })).toBeNull();
    expect(
      within(mainRow).getByText('草稿状态的 Ad Group 只能通过 Launch 成功后启用（不能直接切换）'),
    ).toBeInTheDocument();
  });
});

describe('F3 · Mappings Tab（只读）', () => {
  it('无映射空态（camp-1）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/mappings']);
    expect(await screen.findByText('尚无外部映射')).toBeInTheDocument();
  });

  it('有映射展示（camp-2）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-2/mappings']);
    expect(await screen.findByText('GA-CAMP-1')).toBeInTheDocument();
    expect(screen.getByText('GA-AG-1')).toBeInTheDocument();
    expect(screen.getByText('ENABLED')).toBeInTheDocument();
  });
});

describe('F3 · Launch Tasks Tab', () => {
  it('OWNER：列表 + 详情展开（payload/digest/审批未启用）+ 创建（排队提示）+ 重复 409', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/launch-tasks']);
    expect(await screen.findByText('排队中')).toBeInTheDocument();
    expect(screen.getByText('CREATE_CAMPAIGN')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '查看详情' }));
    expect(await screen.findByText('digest-fixture-1')).toBeInTheDocument();
    expect(screen.getAllByText('未启用').length).toBeGreaterThan(0);
    expect(screen.getByText(/payload（只读）/)).toBeInTheDocument();

    // 等流量源账号选择器加载
    await screen.findByRole('option', { name: 'Google Ads Main（1234567890）' });
    fireEvent.change(screen.getByLabelText('Traffic Source Account'), {
      target: { value: 'tsa-1' },
    });
    fireEvent.click(screen.getByRole('button', { name: '创建 Launch Task' }));
    expect(await screen.findByText('任务已排队，等待执行服务领取。')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getAllByText('排队中')).toHaveLength(2);
    });

    // 相同 payload 在飞 → 409 DATA_CONFLICT
    fireEvent.click(screen.getByRole('button', { name: '创建 Launch Task' }));
    expect(
      await screen.findByText('相同内容的任务已在执行或排队中，请勿重复提交'),
    ).toBeInTheDocument();
  });

  it('OWNER：非 DRAFT 不可创建（禁用 + 原因）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-2/launch-tasks']);
    expect(
      await screen.findByText(
        '仅草稿状态的 Campaign 可创建 Launch Task（当前状态：启用中）。任务成功后 Campaign 会自动启用。',
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建 Launch Task' })).toBeNull();
  });

  it('OWNER：没有 ACTIVE GOOGLE_ADS 账号时引导去流量源账号页', async () => {
    // 用 server.use 覆盖流量源账号列表为「只有 REVOKED 账号」的场景
    server.use(
      http.get(`${API_BASE}/workspaces/:ws/traffic-source-accounts`, () =>
        HttpResponse.json([
          {
            id: 'tsa-2',
            workspaceId: 'ws-1',
            trafficSource: 'GOOGLE_ADS',
            externalAccountId: '9998887770',
            name: 'Google Ads Old',
            currency: 'USD',
            timezone: 'UTC',
            status: 'REVOKED',
            adsPushEnabled: false,
            tokenVersion: 2,
            lastPushAt: null,
            createdAt: '2026-12-30T08:00:00Z',
            updatedAt: '2026-12-30T08:00:00Z',
          },
        ]),
      ),
    );
    signInOwner();
    renderApp(['/w/ws-1/campaigns/camp-1/launch-tasks']);
    expect(await screen.findByText(/没有可用的 Google Ads 流量源账号/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '设置 → 流量源账号' }).getAttribute('href')).toContain(
      '/w/ws-1/settings/integrations#traffic-source-accounts',
    );
  });
});
