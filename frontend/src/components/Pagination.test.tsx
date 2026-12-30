import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { Pagination } from './Pagination';

describe('Pagination（P2：页码跳转）', () => {
  it('跳至页码：1 起输入 → onPageChange(0 起)；越界夹取；非数字忽略', () => {
    const onPageChange = vi.fn();
    render(
      <Pagination
        page={0}
        size={20}
        total={95}
        totalPages={5}
        onPageChange={onPageChange}
        onSizeChange={() => {}}
      />,
    );
    const input = screen.getByLabelText('跳至页码');
    fireEvent.change(input, { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: '跳转' }));
    expect(onPageChange).toHaveBeenLastCalledWith(2);

    fireEvent.change(input, { target: { value: '99' } });
    fireEvent.click(screen.getByRole('button', { name: '跳转' }));
    expect(onPageChange).toHaveBeenLastCalledWith(4);

    fireEvent.change(input, { target: { value: 'abc' } });
    fireEvent.click(screen.getByRole('button', { name: '跳转' }));
    expect(onPageChange).toHaveBeenCalledTimes(2);

    // 回车也触发
    fireEvent.change(input, { target: { value: '2' } });
    fireEvent.keyDown(input, { key: 'Enter' });
    expect(onPageChange).toHaveBeenLastCalledWith(1);
  });

  it('展示「共 N 条 · 第 x–y 条」；单页时不显示跳页；上一页/下一页禁用态', () => {
    const { rerender } = render(
      <Pagination
        page={0}
        size={20}
        total={5}
        totalPages={1}
        onPageChange={() => {}}
        onSizeChange={() => {}}
      />,
    );
    expect(screen.getByText(/共 5 条 · 第 1–5 条/)).toBeInTheDocument();
    expect(screen.queryByLabelText('跳至页码')).toBeNull();
    expect(screen.getByRole('button', { name: '上一页' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '下一页' })).toBeDisabled();

    rerender(
      <Pagination
        page={1}
        size={20}
        total={95}
        totalPages={5}
        onPageChange={() => {}}
        onSizeChange={() => {}}
      />,
    );
    expect(screen.getByRole('button', { name: '上一页' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '下一页' })).toBeEnabled();
    expect(screen.getByText(/共 95 条 · 第 21–40 条/)).toBeInTheDocument();
  });
});
