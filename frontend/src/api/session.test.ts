// 会话测试（jsdom）：refresh 存储、单飞、主动刷新、失败清会话、轮换后不重复刷新、登出、会话结束事件。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const API = 'http://localhost:3000/api/v1';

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

describe('api session (F1)', () => {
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

  it('refresh 存入 ao.refresh（localStorage 共享），access 只在内存、不落存储；快照可订阅', async () => {
    const session = await loadSession();
    const listener = vi.fn();
    session.subscribeSession(listener);

    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    expect(session.peekAccessToken()).toBe('access-1');
    expect(session.getSessionSnapshot()).toEqual({
      accessToken: 'access-1',
      expiresAt: expect.any(Number),
      endReason: null,
    });
    expect(listener).toHaveBeenCalledTimes(1);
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
    expect(url).toBe(`${API}/auth/refresh`);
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

  it('refresh 失败（401 重放检测）：清 refresh、清内存 access，快照 endReason=refresh-failed', async () => {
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
    expect(session.getSessionSnapshot()).toMatchObject({
      accessToken: null,
      endReason: 'refresh-failed',
    });
    // 结束原因标记供其它标签页从 storage 事件读取
    expect(localStorage.getItem('ao.session-end') ?? '').toContain('refresh-failed');
  });

  it('没有 refresh token 时 refreshAccessToken 返回 null 且不发请求', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();

    await expect(session.refreshAccessToken()).resolves.toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('refresh 已被其它标签页轮换：不调用 /auth/refresh，也不清掉新 refresh / 不结束会话', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });
    // 模拟另一标签页正持有租约锁：本标签页 refresh 触发时先拿到 startedWith=refresh-1，
    // 等锁期间对方完成轮换（ao.refresh 变为 refresh-other）。租约锁键名见 session.ts（设计 §3.4）。
    localStorage.setItem(
      'ao.refresh.lock',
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
    expect(session.getSessionSnapshot().endReason).toBeNull();
  });

  it('logoutCurrentBrowser：POST /auth/logout 一次（带当前 refresh）→ 清会话并广播 logout', async () => {
    const fetchMock = vi.fn().mockResolvedValue(fakeResponse(204, undefined));
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    await session.logoutCurrentBrowser();

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe(`${API}/auth/logout`);
    expect(init.method).toBe('POST');
    expect(JSON.parse(String(init.body))).toEqual({ refreshToken: 'refresh-1' });
    expect(localStorage.getItem('ao.refresh')).toBeNull();
    expect(session.peekAccessToken()).toBeNull();
    expect(session.getSessionSnapshot()).toMatchObject({ accessToken: null, endReason: 'logout' });

    session.consumeSessionEnd();
    expect(session.getSessionSnapshot().endReason).toBeNull();
  });

  it('登出接口失败也继续清本地会话（不阻塞退出）', async () => {
    const fetchMock = vi.fn().mockRejectedValue(new TypeError('Failed to fetch'));
    vi.stubGlobal('fetch', fetchMock);
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    await session.logoutCurrentBrowser();

    expect(localStorage.getItem('ao.refresh')).toBeNull();
    expect(session.getSessionSnapshot().endReason).toBe('logout');
  });

  it('新登录会清掉会话结束标记并恢复 endReason=null', async () => {
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });
    session.clearSession('logout');
    expect(localStorage.getItem('ao.session-end')).not.toBeNull();

    session.setSession({ accessToken: 'access-2', expiresIn: 900, refreshToken: 'refresh-2' });

    expect(localStorage.getItem('ao.session-end')).toBeNull();
    expect(session.getSessionSnapshot()).toMatchObject({
      accessToken: 'access-2',
      endReason: null,
    });
  });

  it('其它标签页清掉 ao.refresh（storage 事件）→ 本页按共享标记的原因结束会话', async () => {
    const session = await loadSession();
    session.initSessionSync();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });
    localStorage.setItem('ao.session-end', JSON.stringify({ reason: 'logout', at: Date.now() }));

    window.dispatchEvent(new StorageEvent('storage', { key: 'ao.refresh', newValue: null }));

    expect(session.getSessionSnapshot()).toMatchObject({
      accessToken: null,
      endReason: 'logout',
    });
  });

  it('clearSession 清内存 access 与共享 refresh', async () => {
    const session = await loadSession();
    session.setSession({ accessToken: 'access-1', expiresIn: 900, refreshToken: 'refresh-1' });

    session.clearSession();

    expect(session.peekAccessToken()).toBeNull();
    expect(localStorage.getItem('ao.refresh')).toBeNull();
    expect(session.getSessionSnapshot().endReason).toBe('logout');
  });
});
