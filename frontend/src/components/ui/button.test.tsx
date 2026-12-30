import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Button } from './button';

describe('Button', () => {
  it('渲染文本并在点击时触发 onClick', () => {
    const onClick = vi.fn();
    render(<Button onClick={onClick}>保存</Button>);
    const button = screen.getByRole('button', { name: '保存' });
    expect(button).toBeEnabled();
    fireEvent.click(button);
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it('loading 时禁用、阻止点击并给出“加载中”文案', () => {
    const onClick = vi.fn();
    render(
      <Button loading onClick={onClick}>
        保存
      </Button>,
    );
    const button = screen.getByRole('button', { name: /保存/ });
    expect(button).toBeDisabled();
    expect(button).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByText('加载中')).toBeInTheDocument();
    fireEvent.click(button);
    expect(onClick).not.toHaveBeenCalled();
  });

  it('disabled 时不触发点击', () => {
    const onClick = vi.fn();
    render(
      <Button disabled onClick={onClick}>
        提交
      </Button>,
    );
    fireEvent.click(screen.getByRole('button', { name: '提交' }));
    expect(onClick).not.toHaveBeenCalled();
  });

  it('asChild 时把按钮样式透传到子元素（渲染为链接）', () => {
    render(
      <Button asChild>
        <a href="/login">去登录</a>
      </Button>,
    );
    const link = screen.getByRole('link', { name: '去登录' });
    expect(link.tagName).toBe('A');
    expect(link.className).toContain('bg-primary');
  });
});
