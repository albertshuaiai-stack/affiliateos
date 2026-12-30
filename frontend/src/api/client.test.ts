// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const sessionMock = vi.hoisted(() => ({
  getAccessToken: vi.fn<() => Promise<string | null>>(),
  refreshAccessToken: vi.fn(),
}));

vi.mock('./session', () => sessionMock);

import { apiRequest, buildApiUrl } from './client';
import { ApiError } from './problem';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function callOf(fetchMock: ReturnType<typeof vi.fn>, index = 0): [string, RequestInit] {
  return fetchMock.mock.calls[index] as [string, RequestInit];
}

function headersOf(init: RequestInit): Headers {
  return init.headers as Headers;
}

describe('api client', () => {
  beforeEach(() => {
    sessionMock.getAccessToken.mockReset().mockResolvedValue('access-1');
    sessionMock.refreshAccessToken.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('同源 base /api/v1，附带 Bearer access 并解析 JSON', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({ ok: true }));
    vi.stubGlobal('fetch', fetchMock);

    const result = await apiRequest<{ ok: boolean }>('/workspaces/ws/campaigns');

    expect(result).toEqual({ ok: true });
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = callOf(fetchMock);
    expect(url).toBe('/api/v1/workspaces/ws/campaigns');
    expect(headersOf(init).get('Authorization')).toBe('Bearer access-1');
    expect(headersOf(init).get('Accept')).toBe('application/json');
    expect(init.credentials).toBe('same-origin');
  });

  it('对象 body 自动 JSON 序列化，204 返回 undefined', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ id: 'c1' }, 201))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await apiRequest('/workspaces/ws/campaigns', { method: 'POST', body: { name: 'demo' } });
    const [, init] = callOf(fetchMock);
    expect(init.method).toBe('POST');
    expect(headersOf(init).get('Content-Type')).toBe('application/json');
    expect(init.body).toBe('{"name":"demo"}');

    const empty = await apiRequest('/workspaces/ws/campaigns/c1', { method: 'DELETE' });
    expect(empty).toBeUndefined();
  });

  it('401 → refresh 一次 → 重放原请求一次', async () => {
    sessionMock.refreshAccessToken.mockResolvedValue({
      token: 'access-2',
      expiresAt: Date.now() + 60_000,
    });
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ status: 401, code: 'UNAUTHENTICATED' }, 401))
      .mockResolvedValueOnce(jsonResponse({ id: 'c1' }));
    vi.stubGlobal('fetch', fetchMock);

    const result = await apiRequest<{ id: string }>('/workspaces/ws/campaigns');

    expect(result).toEqual({ id: 'c1' });
    expect(sessionMock.refreshAccessToken).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('重放后仍 401：不再 refresh，抛出 401 ApiError', async () => {
    sessionMock.refreshAccessToken.mockResolvedValue({
      token: 'access-2',
      expiresAt: Date.now() + 60_000,
    });
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ status: 401, code: 'UNAUTHENTICATED' }, 401))
      .mockResolvedValueOnce(jsonResponse({ status: 401, code: 'UNAUTHENTICATED' }, 401));
    vi.stubGlobal('fetch', fetchMock);

    await expect(apiRequest('/workspaces/ws/campaigns')).rejects.toMatchObject({
      status: 401,
      code: 'UNAUTHENTICATED',
    });
    expect(sessionMock.refreshAccessToken).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('refresh 失败：不再重放，抛出原始 401', async () => {
    sessionMock.refreshAccessToken.mockRejectedValue(new Error('refresh failed'));
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ status: 401, code: 'UNAUTHENTICATED' }, 401));
    vi.stubGlobal('fetch', fetchMock);

    await expect(apiRequest('/workspaces/ws/campaigns')).rejects.toMatchObject({
      status: 401,
      code: 'UNAUTHENTICATED',
    });
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('403 永不触发 refresh，code 映射为中文文案', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ status: 403, code: 'WORKSPACE_ACCESS_DENIED' }, 403));
    vi.stubGlobal('fetch', fetchMock);

    await expect(apiRequest('/workspaces/ws/campaigns')).rejects.toMatchObject({
      status: 403,
      code: 'WORKSPACE_ACCESS_DENIED',
      message: '你没有访问该资源或执行该操作的权限',
    });
    expect(sessionMock.refreshAccessToken).not.toHaveBeenCalled();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('匿名端点（auth:false）：不带 Authorization，401 不 refresh', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ status: 401, code: 'INVALID_CREDENTIALS' }, 401));
    vi.stubGlobal('fetch', fetchMock);

    await expect(
      apiRequest('/auth/login', { method: 'POST', body: { email: 'a@b.c' }, auth: false }),
    ).rejects.toMatchObject({
      status: 401,
      code: 'INVALID_CREDENTIALS',
      message: '邮箱或密码错误',
    });
    expect(headersOf(callOf(fetchMock)[1]).get('Authorization')).toBeNull();
    expect(sessionMock.refreshAccessToken).not.toHaveBeenCalled();
  });

  it('400 VALIDATION_FAILED 保留字段级 errors', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(
      jsonResponse(
        {
          status: 400,
          code: 'VALIDATION_FAILED',
          detail: '字段校验失败',
          errors: [{ field: 'code', code: 'INVALID' }],
        },
        400,
      ),
    );
    vi.stubGlobal('fetch', fetchMock);

    const error = await apiRequest('/workspaces/ws/campaigns').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).fields).toEqual([{ field: 'code', code: 'INVALID' }]);
    expect((error as ApiError).message).toBe('输入内容有误，请检查后重试');
  });

  it('5xx / 网络异常不自动重试，统一为 ApiError', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ status: 500, code: 'INTERNAL_SERVER_ERROR' }, 500));
    vi.stubGlobal('fetch', fetchMock);

    await expect(apiRequest('/workspaces/ws/campaigns')).rejects.toMatchObject({
      status: 500,
      code: 'INTERNAL_SERVER_ERROR',
    });
    expect(fetchMock).toHaveBeenCalledTimes(1);

    const networkFetch = vi.fn().mockRejectedValue(new TypeError('Failed to fetch'));
    vi.stubGlobal('fetch', networkFetch);
    await expect(apiRequest('/workspaces/ws/campaigns')).rejects.toMatchObject({
      status: 0,
      code: 'NETWORK_ERROR',
    });
    expect(networkFetch).toHaveBeenCalledTimes(1);
  });

  it('只允许站内相对路径（防止把请求/token 发往外部）', () => {
    expect(buildApiUrl('/workspaces')).toBe('/api/v1/workspaces');
    expect(buildApiUrl('auth/login')).toBe('/api/v1/auth/login');
    expect(() => buildApiUrl('https://evil.example/steal')).toThrow();
  });
});
