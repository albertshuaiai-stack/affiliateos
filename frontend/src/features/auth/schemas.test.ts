import { describe, expect, it } from 'vitest';
import {
  createWorkspaceSchema,
  emailSchema,
  loginSchema,
  registerSchema,
  resendVerificationSchema,
} from './schemas';

describe('表单 schema（镜像后端约束；UX 层，后端权威）', () => {
  it('login：邮箱必填/格式、密码必填', () => {
    const empty = loginSchema.safeParse({ email: '', password: '' });
    expect(empty.success).toBe(false);
    if (!empty.success) {
      const messages = empty.error.issues.map((issue) => issue.message);
      expect(messages).toContain('请输入邮箱');
      expect(messages).toContain('请输入密码');
    }
    expect(loginSchema.safeParse({ email: ' owner@example.com ', password: 'x' }).success).toBe(
      true,
    );
    expect(loginSchema.safeParse({ email: 'not-an-email', password: 'x' }).success).toBe(false);
    expect(loginSchema.safeParse({ email: 'a@b.co', password: 'x'.repeat(73) }).success).toBe(
      false,
    );
  });

  it('register：displayName 2..120、password 12..72、workspaceName 可空且 ≤120', () => {
    const base = { email: 'a@b.co', displayName: 'Al', password: '0123456789ab' };
    expect(registerSchema.safeParse(base).success).toBe(true);
    expect(registerSchema.safeParse({ ...base, displayName: 'A' }).success).toBe(false);
    expect(registerSchema.safeParse({ ...base, password: '0123456789a' }).success).toBe(false);
    expect(registerSchema.safeParse({ ...base, password: 'x'.repeat(73) }).success).toBe(false);
    expect(registerSchema.safeParse({ ...base, workspaceName: '' }).success).toBe(true);
    expect(registerSchema.safeParse({ ...base, workspaceName: 'x'.repeat(121) }).success).toBe(
      false,
    );
  });

  it('resendVerification / createWorkspace / emailSchema', () => {
    expect(resendVerificationSchema.safeParse({ email: 'a@b.co' }).success).toBe(true);
    expect(resendVerificationSchema.safeParse({ email: 'nope' }).success).toBe(false);
    expect(createWorkspaceSchema.safeParse({ name: 'Acme' }).success).toBe(true);
    expect(createWorkspaceSchema.safeParse({ name: '   ' }).success).toBe(false);
    expect(createWorkspaceSchema.safeParse({ name: 'x'.repeat(121) }).success).toBe(false);
    expect(emailSchema.safeParse('  owner@example.com  ').success).toBe(true);
  });
});
