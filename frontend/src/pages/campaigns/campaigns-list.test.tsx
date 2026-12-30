import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F3 · Campaigns 列表 /campaigns', () => {
  it('OWNER：列表展示（默认不含归档）+ 状态筛选入 URL + 清除筛选', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/campaigns']);
    expect(await screen.findByRole('heading', { name: 'Campaigns' })).toBeInTheDocument();
    expect(await screen.findByText('US Cashback DRAFT')).toBeInTheDocument();
    expect(screen.getByText('US Cashback ACTIVE')).toBeInTheDocument();
    expect(screen.queryByText('Old Campaign')).toBeNull();
    // 行内：offer 链接 + 预算格式
    expect(screen.getAllByRole('link', { name: 'US Cashback' }).length).toBeGreaterThan(0);
    expect(screen.getByText('100 USD')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('按状态筛选'), { target: { value: 'ACTIVE' } });
    fireEvent.click(screen.getByRole('button', { name: '应用筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('status=ACTIVE');
    });
    await waitFor(() => {
      expect(screen.queryByText('US Cashback DRAFT')).toBeNull();
    });
    expect(screen.getByText('US Cashback ACTIVE')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '清除筛选' }));
    await waitFor(() => {
      expect(router.state.location.search).toBe('');
    });
    expect(await screen.findByText('US Cashback DRAFT')).toBeInTheDocument();
  });

  it('OWNER：勾选「包含已归档」后显示归档 Campaign', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/campaigns']);
    await screen.findByText('US Cashback DRAFT');
    fireEvent.click(screen.getByLabelText('包含已归档'));
    await waitFor(() => {
      expect(router.state.location.search).toContain('includeArchived=1');
    });
    expect(await screen.findByText('Old Campaign')).toBeInTheDocument();
  });

  it('OWNER：新建 Campaign 独立页 /campaigns/new（zod 校验：必填提示）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/campaigns/new']);
    expect(await screen.findByRole('heading', { name: '新建 Campaign' })).toBeInTheDocument();
    // 等 offers 选择器加载（独立页先拉 offers picker）
    await screen.findByRole('option', { name: 'US Cashback（OFF-1）' });
    fireEvent.click(screen.getByRole('button', { name: '创建 Campaign' }));
    expect(await screen.findByText('请选择 Offer')).toBeInTheDocument();
    expect(await screen.findByText('请输入Campaign 名称')).toBeInTheDocument();
    expect(
      await screen.findByText('Country 需为 ISO 3166-1 alpha-2（2 位字母）'),
    ).toBeInTheDocument();
    // FieldError id + 输入 aria-describedby 关联（组件规范 P1）
    expect(screen.getByLabelText('Offer').getAttribute('aria-describedby')).toBe('cc-offer-error');
    expect(screen.getByLabelText('Campaign 名称').getAttribute('aria-describedby')).toBe(
      'cc-name-error',
    );
    expect(screen.getByLabelText('Country').getAttribute('aria-describedby')).toBe(
      'cc-country-error',
    );
  });

  it('OWNER：新建 Campaign（/campaigns/new → 201）→ 进详情并提示默认关联', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/campaigns']);
    await screen.findByText('US Cashback DRAFT');
    fireEvent.click(screen.getByRole('button', { name: '新建 Campaign' }));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/campaigns/new');
    });
    await screen.findByRole('option', { name: 'US Cashback（OFF-1）' });
    fireEvent.change(screen.getByLabelText('Offer'), { target: { value: 'offer-1' } });
    // 选中 offer 后 Country 变为 offer.countries 下拉
    await screen.findByRole('option', { name: 'CA' });
    fireEvent.change(screen.getByLabelText('Campaign 名称'), {
      target: { value: 'Spring Campaign' },
    });
    fireEvent.change(screen.getByLabelText('Country'), { target: { value: 'US' } });
    fireEvent.change(screen.getByLabelText('Daily Budget（可选）'), { target: { value: '25' } });
    fireEvent.change(screen.getByLabelText('Target Type'), { target: { value: 'CPA' } });
    fireEvent.change(screen.getByLabelText('Target Value'), { target: { value: '10.5' } });
    fireEvent.change(screen.getByLabelText('标签（可选）'), { target: { value: 'Q1, spring' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Campaign' }));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/w/ws-1/campaigns/camp-4');
    });
    expect(await screen.findByRole('heading', { name: 'Spring Campaign' })).toBeInTheDocument();
    expect(await screen.findByText(/Campaign 已创建/)).toBeInTheDocument();
    expect(screen.getByText('草稿')).toBeInTheDocument();
    // Tab 入 URL：广告组（?tab=ad-groups）；默认创建一个 Ad Group（Main, 草稿）
    fireEvent.click(screen.getByRole('link', { name: '广告组' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('tab=ad-groups');
    });
    expect(await screen.findByText('Main')).toBeInTheDocument();
  });

  it('MEMBER（只读）：无新建按钮、无包含已归档开关', async () => {
    signInOwner();
    renderApp(['/w/ws-2/campaigns']);
    expect(await screen.findByRole('heading', { name: 'Campaigns' })).toBeInTheDocument();
    expect(await screen.findByText('US Cashback DRAFT')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '新建 Campaign' })).toBeNull();
    expect(screen.queryByLabelText('包含已归档')).toBeNull();
    expect(screen.getByText('只读：你没有修改权限，不能创建/修改 Campaign。')).toBeInTheDocument();
  });
});
