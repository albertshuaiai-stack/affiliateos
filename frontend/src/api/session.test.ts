// 会话骨架测试（jsdom）：refresh 存储、单飞、主动刷新、失败清会话、轮换后不重复刷新。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

function fakeResponse(status: number, body: unknown): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as Response;
}

const NEW_TOKENS = {
  accessToken: 'access-2',
  tokenType: 'Bearer',
  expiresIn: 900,
  refreshToken: 'refresh-2',
};

describe('api session (F0 skeleton)', () => {
  beforeEach(() => {
    vi.resetModules();
    localStorage.clear();
    sessionStorage.clear();
    // jsdom 未实现这两种跨标签页能力：走 localStorage 租约锁 + 无广播路径
    vi.stubGlobal('BroadcastChannel', undefined);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  async function loadSession() {
    return import('./session');
  }

  it('refresh 存入 ao.refresh（localStorage 共享），access 只在内存、不落存储', async () => {
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    expect(session.peekAccessToken()).toBe('access-1');
    expect(session.isRefreshStorageShared()).toBe(true);
    const stored = JSON.parse(localStorage.getItem('ao.refresh') ?? '{}') as { token?: string };
    expect(stored.token).toBe('refresh-1');
    const dump = Object.keys(localStorage)
      .map((key) => `${key}=${localStorage.getItem(key) ?? ''}`)
      .join('|');
    expect(dump).not.toContain('access-1');
  });

  it('并发 refresh 单飞：只调用一次 /auth/refresh，并轮换 refresh', async () => {
    const fetchMock = vi.fn().mockResolvedValue(fakeResponse(200, NEW_TOKENS));
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    const [first, second] = await Promise.all([
      session.refreshAccessToken(),
      session.refreshAccessToken(),
    ]);

    expect(first?.token).toBe('access-2');
    expect(second?.token).toBe('access-2');
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/auth/refresh');
    expect(init.method).toBe('POST');
    expect(JSON.parse(String(init.body))).toEqual({ refreshToken: 'refresh-1' });
    const stored = JSON.parse(localStorage.getItem('ao.refresh') ?? '{}') as { token?: string };
    expect(stored.token).toBe('refresh-2');
    expect(session.peekAccessToken()).toBe('access-2');
  });

  it('access 即将过期（<30s）时 getAccessToken 先刷新', async () => {
    const fetchMock = vi.fn().mockResolvedValue(fakeResponse(200, NEW_TOKENS));
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 10, refreshToken: 'refresh-1' });

    await expect(session.getAccessToken()).resolves.toBe('access-2');
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('refresh 失败（401 重放检测）：清 refresh、清内存 access，并抛出 ApiError', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(fakeResponse(401, { status: 401, code: 'INVALID_REFRESH_TOKEN' }));
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    await expect(session.refreshAccessToken()).rejects.toMatchObject({
      status: 401,
      code: 'INVALID_REFRESH_TOKEN',
    });
    expect(localStorage.getItem('ao.refresh')).toBeNull();
    expect(session.peekAccessToken()).toBeNull();
  });

  it('没有 refresh token 时 refreshAccessToken 返回 null 且不发请求', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();

    await expect(session.refreshAccessToken()).resolves.toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('refresh 已被其它标签页轮换：不调用 /auth/refresh，也不清掉新 refresh', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });
    // 模拟另一标签页正持有租约锁：本标签页 refresh 触发时先拿到 startedWith=refresh-1，
    // 等锁期间对方完成轮换（ao.refresh 变为 refresh-other）。租约锁键名见 session.ts（设计 §3.4）。
    const leaseKey = 'ao.refresh.lock';
    localStorage.setItem(
      leaseKey,
      JSON.stringify({ tabId: 'other-tab', expiresAt: Date.now() + 120 }),
    );
    const pending = session.refreshAccessToken();
    localStorage.setItem(
      'ao.refresh',
      JSON.stringify({ token: 'refresh-other', updatedAt: Date.now() }),
    );

    await expect(pending).rejects.toThrow();
    expect(fetchMock).not.toHaveBeenCalled();
    const stored = JSON.parse(localStorage.getItem('ao.refresh') ?? '{}') as { token?: string };
    expect(stored.token).toBe('refresh-other');
  });

  it('clearSession 清内存 access 与共享 refresh', async () => {
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    session.clearSession();

    expect(session.peekAccessToken()).toBeNull();
    expect(localStorage.getItem('ao.refresh')).toBeNull();
  });
});
