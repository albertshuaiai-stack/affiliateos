import { env } from '@/lib/env';
import {
  ApiError,
  NETWORK_ERROR_CODE,
  problemMessage,
  toProblemDetail,
  type ApiFieldError,
} from './problem';
import { getAccessToken, refreshAccessToken } from './session';

/**
 * API client 基础（F0）：
 * - base /api/v1 同源；`Authorization: Bearer <accessToken>`；
 * - ProblemDetail + code 解析为 ApiError（中文 message）；
 * - 401：单飞 refresh + 原请求重放一次（跨标签页协调在 session.ts）；403 不刷新；
 * - 5xx / 网络错误不自动重试（写请求尤其不能自动重试，避免重复创建）。
 */
export interface ApiRequestOptions extends Omit<RequestInit, 'body' | 'headers'> {
  /** 请求体：对象/数组自动 JSON 序列化；FormData/Blob/字符串原样发送 */
  body?: unknown;
  headers?: HeadersInit;
  /** 是否附加 Authorization（登录/注册/刷新等匿名端点传 false），默认 true */
  auth?: boolean;
  /** 401 时是否允许 refresh + 重放一次；默认跟随 auth（auth=true 时开启） */
  retryOn401?: boolean;
}

export function buildApiUrl(path: string): string {
  if (/^[a-z][a-z0-9+.-]*:/i.test(path)) {
    throw new Error('apiRequest: path must be site-relative (absolute URLs are not allowed)');
  }
  const normalized = path.startsWith('/') ? path : `/${path}`;
  return `${env.apiBase}${normalized}`;
}

function isAbortError(error: unknown): boolean {
  return error instanceof Error && error.name === 'AbortError';
}

async function toApiError(response: Response): Promise<ApiError> {
  let payload: unknown;
  try {
    payload = await response.json();
  } catch {
    payload = undefined;
  }
  const problem = toProblemDetail(payload);
  const status = response.status;
  const code = problem?.code ?? `HTTP_${status}`;
  const fields: ApiFieldError[] = Array.isArray(problem?.errors) ? problem.errors : [];
  return new ApiError({
    status,
    code,
    message: problemMessage(problem?.code, status, problem?.detail),
    detail: problem?.detail,
    fields,
    body: payload,
  });
}

async function parseSuccess<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as unknown as T;
  const contentType = response.headers.get('content-type') ?? '';
  if (!contentType.includes('application/json')) {
    const text = await response.text();
    return (text.length > 0 ? text : undefined) as unknown as T;
  }
  return (await response.json()) as T;
}

interface RequestState {
  init: Omit<RequestInit, 'body' | 'headers'>;
  headers: HeadersInit | undefined;
  body: unknown;
  auth: boolean;
  canRetry: boolean;
  retried: boolean;
}

async function sendRequest<T>(url: string, state: RequestState): Promise<T> {
  const headers = new Headers(state.headers);
  headers.set('Accept', 'application/json');

  let requestBody: BodyInit | undefined;
  if (state.body !== undefined && state.body !== null) {
    const isRawBody =
      typeof state.body === 'string' ||
      state.body instanceof URLSearchParams ||
      (typeof FormData !== 'undefined' && state.body instanceof FormData) ||
      (typeof Blob !== 'undefined' && state.body instanceof Blob);
    if (isRawBody) {
      requestBody = state.body as BodyInit;
    } else {
      headers.set('Content-Type', 'application/json');
      requestBody = JSON.stringify(state.body);
    }
  }

  if (state.auth) {
    const token = await getAccessToken();
    if (token) headers.set('Authorization', `Bearer ${token}`);
  }

  let response: Response;
  try {
    response = await fetch(url, {
      ...state.init,
      headers,
      body: requestBody,
      credentials: state.init.credentials ?? 'same-origin',
    });
  } catch (error) {
    if (isAbortError(error)) throw error;
    throw new ApiError({
      status: 0,
      code: NETWORK_ERROR_CODE,
      message: '网络异常，请检查网络后重试',
    });
  }

  if (response.status === 401 && state.auth && state.canRetry && !state.retried) {
    let refreshed = false;
    try {
      refreshed = (await refreshAccessToken()) !== null;
    } catch {
      refreshed = false;
    }
    if (refreshed) {
      // 只重放一次（retried=true），不会形成刷新循环
      return sendRequest<T>(url, { ...state, retried: true });
    }
  }

  if (!response.ok) throw await toApiError(response);
  return parseSuccess<T>(response);
}

/** 发起 API 请求：`apiRequest<TrackPage>('/workspaces/ws/campaigns')` */
export async function apiRequest<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const { body, headers, auth = true, retryOn401, ...init } = options;
  const canRetry = retryOn401 ?? auth;
  return sendRequest<T>(buildApiUrl(path), {
    init,
    headers,
    body,
    auth,
    canRetry,
    retried: false,
  });
}
