import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('F2 · Programs', () => {
  it('OWNER：默认不含归档；勾选“包含已归档”后显示；URL 同步', async () => {
    signInOwner();
    const { router } = renderApp(['/w/ws-1/affiliate/programs']);
    expect(await screen.findByRole('heading', { name: 'Programs' })).toBeInTheDocument();
    expect(await screen.findByText('BonusArrive US')).toBeInTheDocument();
    expect(screen.queryByText('Old Program')).toBeNull();
    expect(screen.getAllByText('bonus-main').length).toBeGreaterThan(0);

    fireEvent.click(screen.getByLabelText('包含已归档'));
    await waitFor(() => {
      expect(router.state.location.search).toContain('includeArchived=1');
    });
    expect(await screen.findByText('Old Program')).toBeInTheDocument();
  });

  it('OWNER：新建 Program（201）后出现在列表', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/programs']);
    await screen.findByText('BonusArrive US');
    // 等平台账号选择器加载（新建表单的账号下拉来自 accounts 列表）
    await screen.findByRole('option', { name: 'bonus-main' });

    fireEvent.click(screen.getByRole('button', { name: '新建 Program' }));
    fireEvent.change(screen.getByLabelText('平台账号'), { target: { value: 'acc-1' } });
    fireEvent.change(screen.getByLabelText('Program 名称'), { target: { value: 'New Program' } });
    fireEvent.click(screen.getByRole('button', { name: '创建 Program' }));

    expect(await screen.findByText('New Program')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建 Program' })).toBeNull();
  });

  it('OWNER：新建 Program 校验（必填/URL）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/programs']);
    await screen.findByText('BonusArrive US');
    await screen.findByRole('option', { name: 'bonus-main' });
    fireEvent.click(screen.getByRole('button', { name: '新建 Program' }));
    fireEvent.click(screen.getByRole('button', { name: '创建 Program' }));
    expect(await screen.findByText('请选择平台账号')).toBeInTheDocument();
    expect(await screen.findByText('请输入Program 名称')).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Program URL（可选）'), {
      target: { value: 'ftp://bad' },
    });
    fireEvent.click(screen.getByRole('button', { name: '创建 Program' }));
    expect(await screen.findByText('Program URL 必须为 http(s) 链接')).toBeInTheDocument();
  });

  it('OWNER：详情编辑保存 + 归档确认（终态）', async () => {
    signInOwner();
    renderApp(['/w/ws-1/affiliate/programs/prog-1']);
    expect(await screen.findByRole('heading', { name: 'BonusArrive US' })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Program 名称'), {
      target: { value: 'BonusArrive US v2' },
    });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    expect(await screen.findByText('已保存。')).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'BonusArrive US v2' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '归档 Program' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '我已了解后果' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '归档' }));
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: '归档 Program' })).toBeNull();
    });
    expect(screen.getByText('已归档。')).toBeInTheDocument();
    expect(screen.getByText('已归档（终态，不可回退）。')).toBeInTheDocument();
  });

  it('MEMBER：只读（无保存/归档按钮）', async () => {
    signInOwner();
    renderApp(['/w/ws-2/affiliate/programs/prog-1']);
    expect(await screen.findByRole('heading', { name: 'BonusArrive US' })).toBeInTheDocument();
    expect(screen.getByText('只读：你没有修改权限，不能编辑该 Program。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '保存' })).toBeNull();
    expect(screen.queryByRole('button', { name: '归档 Program' })).toBeNull();
  });
});
