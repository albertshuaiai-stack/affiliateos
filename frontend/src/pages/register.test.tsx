import { afterEach, describe, expect, it } from 'vitest';
import { fireEvent, screen } from '@testing-library/react';
import { USER } from '@/test/msw/handlers';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

function fillRegister(values: {
  email: string;
  displayName: string;
  password: string;
  workspaceName?: string;
}): void {
  fireEvent.change(screen.getByLabelText('邮箱'), { target: { value: values.email } });
  fireEvent.change(screen.getByLabelText('显示名称'), { target: { value: values.displayName } });
  fireEvent.change(screen.getByLabelText('密码'), { target: { value: values.password } });
  if (values.workspaceName !== undefined) {
    fireEvent.change(screen.getByLabelText('工作区名称（可选）'), {
      target: { value: values.workspaceName },
    });
  }
}

async function openRegister() {
  const app = renderApp(['/register']);
  await screen.findByRole('heading', { name: '注册' });
  return app;
}

afterEach(() => {
  resetAuthState();
});

describe('注册页 /register', () => {
  it('空提交给出字段级校验错误（对齐后端约束）', async () => {
    await openRegister();
    fireEvent.click(screen.getByRole('button', { name: '注册' }));
    expect(await screen.findByText('请输入邮箱')).toBeInTheDocument();
    expect(await screen.findByText('显示名称至少 2 个字符')).toBeInTheDocument();
    expect(await screen.findByText('密码至少 12 个字符')).toBeInTheDocument();
  });

  it('密码少于 12 位被拒（后端规则 12–72）', async () => {
    await openRegister();
    fillRegister({
      email: USER.email,
      displayName: 'Owner',
      password: 'short-pass',
    });
    fireEvent.click(screen.getByRole('button', { name: '注册' }));
    expect(await screen.findByText('密码至少 12 个字符')).toBeInTheDocument();
  });

  it('注册成功（202）→ 提示查收验证邮件，不自动登录；可重发验证邮件', async () => {
    const { router } = await openRegister();
    fillRegister({
      email: USER.email,
      displayName: 'Owner',
      password: 'Password123!',
      workspaceName: 'Acme',
    });
    fireEvent.click(screen.getByRole('button', { name: '注册' }));

    expect(await screen.findByRole('heading', { name: '查收验证邮件' })).toBeInTheDocument();
    expect(screen.getByText(new RegExp(`验证邮件已发送到 ${USER.email}`))).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/register');

    // 202 不自动登录
    fireEvent.click(screen.getByRole('button', { name: '重新发送验证邮件' }));
    expect(await screen.findByText(/验证邮件已重新发送/)).toBeInTheDocument();
  });

  it('重发遇到 503（RATE_LIMIT_SERVICE_UNAVAILABLE）显示 code 映射文案', async () => {
    await openRegister();
    fillRegister({
      email: 'limited@example.com',
      displayName: 'Owner',
      password: 'Password123!',
    });
    fireEvent.click(screen.getByRole('button', { name: '注册' }));
    await screen.findByRole('heading', { name: '查收验证邮件' });

    fireEvent.click(screen.getByRole('button', { name: '重新发送验证邮件' }));
    expect(await screen.findByText('服务暂不可用，请稍后重试')).toBeInTheDocument();
  });
});
