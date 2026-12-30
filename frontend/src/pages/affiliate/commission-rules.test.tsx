import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F2 · 佣金规则（Offer 详情 Tab）', () => {
  it('列表：默认不含归档；勾选后显示归档；阶梯摘要', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/affiliate/offers/offer-1/commission-rules']);
    expect(await screen.findByRole('heading', { name: '佣金规则' })).toBeInTheDocument();
    expect(await screen.findByText('12.5%')).toBeInTheDocument();
    expect(screen.getByText(/2 档（0–100：5%；100\+：8%）/)).toBeInTheDocument();
    expect(screen.queryByText('固定金额')).toBeNull();

    fireEvent.click(screen.getByLabelText('包含已归档'));
    await waitFor(() => {
      expect(router.state.location.search).toContain('includeArchived=1');
    });
    expect(await screen.findByText('固定金额')).toBeInTheDocument();
  });

  it('新建阶梯规则（tiers 动态行）→ 出现在列表', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/offers/offer-1/commission-rules']);
    await screen.findByText('12.5%');

    fireEvent.click(screen.getByRole('button', { name: '新建规则' }));
    fireEvent.change(screen.getByLabelText('规则类型'), {
      target: { value: 'TIERED_PERCENTAGE' },
    });
    fireEvent.change(screen.getByLabelText('币种（ISO-4217）'), { target: { value: 'USD' } });
    fireEvent.change(screen.getByLabelText('生效日期'), { target: { value: '2026-04-01' } });
    fireEvent.change(screen.getByLabelText('第 1 档起始金额'), { target: { value: '0' } });
    fireEvent.change(screen.getByLabelText('第 1 档结束金额'), { target: { value: '50' } });
    fireEvent.change(screen.getByLabelText('第 1 档费率（%）'), { target: { value: '6' } });
    fireEvent.click(screen.getByRole('button', { name: '添加阶梯' }));
    fireEvent.change(screen.getByLabelText('第 2 档起始金额'), { target: { value: '50' } });
    fireEvent.change(screen.getByLabelText('第 2 档费率（%）'), { target: { value: '9' } });
    fireEvent.click(screen.getByRole('button', { name: '创建规则' }));

    expect(await screen.findByText(/0–50：6%；50\+：9%/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建规则' })).toBeNull();
  });

  it('阶梯校验：不连续 / 费率缺失 → 显示错误且不提交', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/offers/offer-1/commission-rules']);
    await screen.findByText('12.5%');

    fireEvent.click(screen.getByRole('button', { name: '新建规则' }));
    fireEvent.change(screen.getByLabelText('规则类型'), {
      target: { value: 'TIERED_PERCENTAGE' },
    });
    fireEvent.change(screen.getByLabelText('币种（ISO-4217）'), { target: { value: 'USD' } });
    fireEvent.change(screen.getByLabelText('生效日期'), { target: { value: '2026-05-01' } });
    fireEvent.change(screen.getByLabelText('第 1 档起始金额'), { target: { value: '0' } });
    fireEvent.change(screen.getByLabelText('第 1 档结束金额'), { target: { value: '100' } });
    fireEvent.change(screen.getByLabelText('第 1 档费率（%）'), { target: { value: '5' } });
    fireEvent.click(screen.getByRole('button', { name: '添加阶梯' }));
    fireEvent.change(screen.getByLabelText('第 2 档起始金额'), { target: { value: '150' } });
    fireEvent.change(screen.getByLabelText('第 2 档费率（%）'), { target: { value: '8' } });
    fireEvent.click(screen.getByRole('button', { name: '创建规则' }));

    expect(await screen.findByText(/阶梯必须连续且不重叠/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '创建规则' })).toBeInTheDocument();
  });

  it('百分比规则缺费率 → 显示错误', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/offers/offer-1/commission-rules']);
    await screen.findByText('12.5%');
    fireEvent.click(screen.getByRole('button', { name: '新建规则' }));
    fireEvent.change(screen.getByLabelText('币种（ISO-4217）'), { target: { value: 'USD' } });
    fireEvent.change(screen.getByLabelText('生效日期'), { target: { value: '2026-06-01' } });
    fireEvent.click(screen.getByRole('button', { name: '创建规则' }));
    expect(
      await screen.findByText('百分比费率必须大于 0 且不超过 100（最多 6 位小数）'),
    ).toBeInTheDocument();
  });

  it('列表行归档（确认对话框）→ 从 ACTIVE 列表消失', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/offers/offer-1/commission-rules']);
    await screen.findByText('12.5%');

    fireEvent.click(screen.getAllByRole('button', { name: '归档' })[0]);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('归档佣金规则？')).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '归档' }));

    await waitFor(() => {
      expect(screen.queryByText('12.5%')).toBeNull();
    });
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).toBeNull();
    });
  });

  it('MEMBER：只读（无新建/归档按钮）', async () => {
    signInOwner();
    renderApp(['/w/ws-2/affiliate/offers/offer-1/commission-rules']);
    expect(await screen.findByRole('heading', { name: '佣金规则' })).toBeInTheDocument();
    expect(await screen.findByText('12.5%')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '新建规则' })).toBeNull();
    expect(screen.queryByRole('button', { name: '归档' })).toBeNull();
  });

  it('规则详情：编辑保存（费率 12.5 → 15）+ 归档（终态）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/commission-rules/rule-1']);
    expect(await screen.findByRole('heading', { name: '佣金规则' })).toBeInTheDocument();
    const rateInput = screen.getByLabelText(/费率（%/);
    expect(rateInput).toHaveValue('12.5');
    fireEvent.change(rateInput, { target: { value: '15' } });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    expect(await screen.findByText('已保存。')).toBeInTheDocument();
    expect(await screen.findByText('15%')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '归档规则' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: '归档规则' })).toBeNull();
    });
    expect(screen.getByText('已归档（终态，不可编辑/恢复）。')).toBeInTheDocument();
  });
});
