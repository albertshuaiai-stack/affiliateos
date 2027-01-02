import { afterEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { SecretRevealDialog } from './SecretRevealDialog';

const SECRET = 'tok-ONE-TIME-9f3a7b';

function storageValues(): string {
  const parts: string[] = [];
  for (const storage of [window.localStorage, window.sessionStorage]) {
    for (let i = 0; i < storage.length; i += 1) {
      const key = storage.key(i);
      if (key) parts.push(key, storage.getItem(key) ?? '');
    }
  }
  return parts.join('|');
}

function mockClipboard(writeText: (text: string) => Promise<void>): void {
  Object.defineProperty(window.navigator, 'clipboard', {
    value: { writeText },
    configurable: true,
  });
}

afterEach(() => {
  vi.restoreAllMocks();
});

/**
 * 小架 P2②（一次性 token 安全确认）：仅一次展示、关闭即清（DOM 无残留）、
 * 不进 localStorage/sessionStorage/console、clipboard 失败有降级提示。
 */
describe('SecretRevealDialog（一次性 secret 安全）', () => {
  it('显示 secret；关闭（卸载）后 DOM 无残留；不写入 storage；console 不含 secret', async () => {
    const calls: string[] = [];
    const logSpy = vi
      .spyOn(console, 'log')
      .mockImplementation((...args) => calls.push(args.join(' ')));
    const warnSpy = vi
      .spyOn(console, 'warn')
      .mockImplementation((...args) => calls.push(args.join(' ')));
    const errorSpy = vi
      .spyOn(console, 'error')
      .mockImplementation((...args) => calls.push(args.join(' ')));
    mockClipboard(vi.fn().mockResolvedValue(undefined));

    const { unmount } = render(
      <SecretRevealDialog
        title="账号已创建：token 仅显示一次"
        secret={SECRET}
        onClose={() => {}}
      />,
    );
    expect(screen.getByText(SECRET)).toBeInTheDocument();
    expect(storageValues()).not.toContain(SECRET);

    fireEvent.click(screen.getByRole('button', { name: '复制' }));
    expect(await screen.findByText('已复制')).toBeInTheDocument();
    expect(storageValues()).not.toContain(SECRET);

    // 关闭（调用方卸载组件）→ DOM 无 secret 残留；控制台从未输出 secret
    unmount();
    expect(document.body.innerHTML).not.toContain(SECRET);
    expect(document.body.textContent ?? '').not.toContain(SECRET);
    expect(calls.join('\n')).not.toContain(SECRET);
    expect(logSpy).not.toHaveBeenCalled();
    expect(warnSpy).not.toHaveBeenCalled();
    expect(errorSpy).not.toHaveBeenCalled();
  });

  it('clipboard 不可用/失败：不静默，提示手动复制（Ctrl+C）', async () => {
    mockClipboard(vi.fn().mockRejectedValue(new Error('denied')));
    render(<SecretRevealDialog title="Webhook 令牌已生成" secret={SECRET} onClose={() => {}} />);
    fireEvent.click(screen.getByRole('button', { name: '复制' }));
    expect(await screen.findByText('已选中内容，请按 Ctrl+C 复制。')).toBeInTheDocument();
    // 仍显示 secret（不因复制失败丢值），且可点击「我已保存（关闭）」
    expect(screen.getByText(SECRET)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '我已保存（关闭）' })).toBeEnabled();
  });

  it('只有「我已保存（关闭）」触发 onClose（ESC/遮罩不关闭）', () => {
    const onClose = vi.fn();
    render(<SecretRevealDialog title="邀请已创建" secret={SECRET} onClose={onClose} />);
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onClose).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: '我已保存（关闭）' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
