import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F2 · Offers', () => {
  it('OWNER：默认不含归档；勾选“包含已归档”后显示；URL 同步', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/affiliate/offers']);
    expect(await screen.findByRole('heading', { name: 'Offers' })).toBeInTheDocument();
    expect(await screen.findByText('US Cashback')).toBeInTheDocument();
    expect(screen.queryByText('Archived Offer')).toBeNull();
    // Program 名称来自 programs picker
    expect(screen.getAllByText('BonusArrive US').length).toBeGreaterThan(0);

    fireEvent.click(screen.getByLabelText('包含已归档'));
    await waitFor(() => {
      expect(router.state.location.search).toContain('includeArchived=1');
    });
    expect(await screen.findByText('Archived Offer')).toBeInTheDocument();
  });

  it('OWNER：新建 Offer 校验（URL / 点击标识）→ 修正后创建成功', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/offers']);
    await screen.findByText('US Cashback');
    // 等 Program 选择器加载（筛选下拉与新建表单共用 programs picker）
    await screen.findByRole('option', { name: 'BonusArrive US' });

    fireEvent.click(screen.getByRole('button', { name: '新建 Offer' }));
    fireEvent.change(screen.getByLabelText('Program'), { target: { value: 'prog-1' } });
    fireEvent.change(screen.getByLabelText('Offer 名称'), { target: { value: 'New Offer' } });
    fireEvent.change(screen.getByLabelText('Landing URL'), { target: { value: 'ftp://bad' } });
    fireEvent.change(screen.getByLabelText('Tracking URL'), {
      target: { value: 'https://x.com/t?subid=abc' },
    });
    fireEvent.click(screen.getByRole('button', { name: '创建 Offer' }));

    expect(await screen.findByText('Landing URL 必须为 http(s) 链接')).toBeInTheDocument();
    expect(
      await screen.findByText('Tracking URL 不能包含 subid/sub2id 参数或占位符'),
    ).toBeInTheDocument();
    expect(screen.queryByText('New Offer')).toBeNull();

    fireEvent.change(screen.getByLabelText('Landing URL'), {
      target: { value: 'https://example.com/landing' },
    });
    fireEvent.change(screen.getByLabelText('Tracking URL'), {
      target: { value: 'https://example.com/track?aff=1' },
    });
    fireEvent.click(screen.getByRole('button', { name: '创建 Offer' }));

    expect(await screen.findByText('New Offer')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建 Offer' })).toBeNull();
  });

  it('OWNER：详情编辑保存 + 归档确认', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/offers/offer-1']);
    expect(await screen.findByRole('heading', { name: 'US Cashback' })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Offer 名称'), {
      target: { value: 'US Cashback v2' },
    });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    expect(await screen.findByText('已保存。')).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'US Cashback v2' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '归档 Offer' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: '归档 Offer' })).toBeNull();
    });
    expect(
      screen.getByText('已归档（终态，不可回退；不能用于新建 Campaign）。'),
    ).toBeInTheDocument();
  });

  it('MEMBER：只读（无保存/归档按钮）', async () => {
    signInOwner();
    renderApp(['/w/ws-2/affiliate/offers/offer-1']);
    expect(await screen.findByRole('heading', { name: 'US Cashback' })).toBeInTheDocument();
    expect(screen.getByText('只读：你没有修改权限，不能编辑该 Offer。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '保存' })).toBeNull();
    expect(screen.queryByRole('button', { name: '归档 Offer' })).toBeNull();
  });
});
