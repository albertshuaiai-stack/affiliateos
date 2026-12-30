import { apiRequest } from './client';

/** 4.1 认证接口的请求/响应契约（按后端 DTO 对齐；只做 UX，后端权威）。 */
export interface LoginRequest {
  email: string;
  password: string;
}

export interface LoginResponse {
  userId: string;
  email: string;
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  refreshToken: string;
  refreshExpiresIn: number;
}

export interface RegisterRequest {
  email: string;
  displayName: string;
  password: string;
  workspaceName?: string;
}

/** 202 通用响应（注册 / 重发验证邮箱都只返回通用 message，不泄露账号是否存在） */
export interface MessageResponse {
  message: string;
}

export interface AuthMeResponse {
  userId: string;
  email: string;
  tokenType?: string;
  authenticated: boolean;
}

export const authApi = {
  login: (body: LoginRequest) =>
    apiRequest<LoginResponse>('/auth/login', { method: 'POST', body, auth: false }),

  register: (body: RegisterRequest) =>
    apiRequest<MessageResponse>('/auth/register', { method: 'POST', body, auth: false }),

  verifyEmail: (token: string) =>
    apiRequest<void>('/auth/verify-email', { method: 'POST', body: { token }, auth: false }),

  resendVerification: (email: string) =>
    apiRequest<MessageResponse>('/auth/resend-verification', {
      method: 'POST',
      body: { email },
      auth: false,
    }),

  me: () => apiRequest<AuthMeResponse>('/auth/me'),
};
