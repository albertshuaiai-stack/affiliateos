import { z } from 'zod';

/**
 * 表单校验（UX 层镜像后端 Bean Validation；后端仍是权威）。
 * 对齐后端 DTO：
 * - UserRegistrationRequest：email≤320、displayName 2..120、password 12..72、workspaceName≤120（可空）
 * - UserLoginRequest：email≤320、password 1..72
 * - CreateWorkspaceRequest：name≤120
 */
export const emailSchema = z
  .string()
  .trim()
  .min(1, '请输入邮箱')
  .max(320, '邮箱过长')
  .email('邮箱格式不正确');

export const loginSchema = z.object({
  email: emailSchema,
  password: z.string().min(1, '请输入密码').max(72, '密码过长'),
});
export type LoginValues = z.infer<typeof loginSchema>;

export const registerSchema = z.object({
  email: emailSchema,
  displayName: z
    .string()
    .trim()
    .min(2, '显示名称至少 2 个字符')
    .max(120, '显示名称最多 120 个字符'),
  password: z.string().min(12, '密码至少 12 个字符').max(72, '密码最多 72 个字符'),
  workspaceName: z.string().trim().max(120, '工作区名称最多 120 个字符').optional(),
});
export type RegisterValues = z.infer<typeof registerSchema>;

export const resendVerificationSchema = z.object({ email: emailSchema });
export type ResendVerificationValues = z.infer<typeof resendVerificationSchema>;

export const createWorkspaceSchema = z.object({
  name: z.string().trim().min(1, '请输入工作区名称').max(120, '工作区名称最多 120 个字符'),
});
export type CreateWorkspaceValues = z.infer<typeof createWorkspaceSchema>;
