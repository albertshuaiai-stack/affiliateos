import { apiUrl } from './url';
import { ApiError, NETWORK_ERROR_CODE, problemMessage, toProblemDetail } from './problem';
import { getCurrentLocale, tFor } from '@/i18n';

/**
 * 会话与 refresh 协调（F1：按前端设计 v1.1 §3.4 定稿）。
 *
 * - access token 仅存内存（不入 localStorage/sessionStorage/URL/日志）；
 * - refresh token 存 localStorage（ao.refresh，同源共享，单一真相）；localStorage 不可用时降级 sessionStorage（单标签页）；
 * - 标签页内 refreshPromise 单飞；跨标签页用 Web Locks（ao-refresh-lock），不支持时降级 localStorage 租约锁（ao.refresh.lock）；
 * - 持锁后重读 refresh：若已被其它标签页轮换 → 不再调用 /auth/refresh，等待对方广播新 access（避免重放旧 refresh）；
 * - BroadcastChannel（ao-auth）消息：auth:access / auth:logout / auth:who-has-token / auth:refresh-failed；
 * - 刷新失败 → 清 refresh + 清内存 access + 写 ao.session-end 标记 + 广播 → 所有标签页回 /login?next=；
 * - Logout = 退出当前浏览器全部标签页（POST /auth/logout 只由触发标签页调用一次；失败也继续清会话）。
 */
const REFRESH_KEY = 'ao.refresh';
const LEASE_KEY = 'ao.refresh.lock';
const SESSION_END_KEY = 'ao.session-end';
const AUTH_CHANNEL_NAME = 'ao-auth';
const REFRESH_LOCK_NAME = 'ao-refresh-lock';

const PROACTIVE_REFRESH_WINDOW_MS = 30_000;
const BORROW_ACCESS_WAIT_MS = 300;
const ROTATED_ACCESS_WAIT_MS = 1_000;
const LEASE_TTL_MS = 15_000;
const LEASE_POLL_MS = 150;
const LEASE_WAIT_TIMEOUT_MS = 10_000;

export interface AccessToken {
  token: string;
  /** 绝对过期时间（毫秒时间戳） */
  expiresAt: number;
}

/** POST /auth/login 与 POST /auth/refresh 的响应字段（按 4.1 现状） */
export interface TokenResponsePayload {
  accessToken: string;
  tokenType?: string;
  expiresIn: number;
  refreshToken: string;
  refreshExpiresIn?: number;
}

export type SessionEndReason = 'logout' | 'refresh-failed';

/** 会话快照（React 用 useSyncExternalStore 订阅；对象引用只在变化时替换） */
export interface SessionSnapshot {
  accessToken: string | null;
  expiresAt: number | null;
  /** 最近一次会话结束的原因；由 UI 处理后调用 consumeSessionEnd() 清空（一次性事件） */
  endReason: SessionEndReason | null;
}

export type SessionListener = () => void;

type AuthMessage =
  | { type: 'auth:access'; token: string; expiresAt: number }
  | { type: 'auth:logout' }
  | { type: 'auth:who-has-token' }
  | { type: 'auth:refresh-failed' };

interface StoredRefresh {
  token: string;
  updatedAt: number;
}

interface StoredLease {
  tabId: string;
  expiresAt: number;
}

interface StoredSessionEnd {
  reason: SessionEndReason;
  at: number;
}

/**
 * 当前标签页 ID：仅内存（每个标签页模块初始化时生成一个，复制标签页也会得到新值）。
 * 注：设计里写的 localStorage["ao.tab"] 是同源共享键，多标签页会互相覆盖、无法区分标签页；
 * 这里用内存实现同样的"租约锁归属"语义（F0 偏差已报 lead/小审）。
 */
const tabId = createId();
const memory: { access: AccessToken | null } = { access: null };
const listeners = new Set<SessionListener>();
const accessWaiters = new Set<(access: AccessToken) => void>();

let snapshot: SessionSnapshot = { accessToken: null, expiresAt: null, endReason: null };
let refreshPromise: Promise<AccessToken | null> | null = null;
let channel: BroadcastChannel | null | undefined;
let syncInstalled = false;
let cachedStorage: Storage | null | undefined;

class RefreshSupersededError extends Error {
  constructor() {
    super('refresh 已由其它标签页轮换，等待其广播 access 超时');
    this.name = 'RefreshSupersededError';
  }
}

function createId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `tab-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(resolve, ms);
  });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}

function notifyListeners(): void {
  listeners.forEach((listener) => listener());
}

/* ---------------------------------------------------------------- 存储（refresh token） */

function resolveRefreshStorage(): Storage | null {
  try {
    if (typeof localStorage !== 'undefined') {
      const probe = 'ao.storage-probe';
      localStorage.setItem(probe, '1');
      localStorage.removeItem(probe);
      return localStorage;
    }
  } catch {
    // localStorage 不可用（隐私模式 / 被禁用）→ 降级 sessionStorage
  }
  try {
    if (typeof sessionStorage !== 'undefined') return sessionStorage;
  } catch {
    // 两种存储都不可用
  }
  return null;
}

function refreshStorage(): Storage | null {
  if (cachedStorage === undefined) cachedStorage = resolveRefreshStorage();
  return cachedStorage;
}

/** true = localStorage 共享模式；false = sessionStorage 降级（或不可用）模式（设计 §3.4 规则 8）。 */
export function isRefreshStorageShared(): boolean {
  const storage = refreshStorage();
  return storage !== null && typeof localStorage !== 'undefined' && storage === localStorage;
}

function readStoredRefresh(): string | null {
  const storage = refreshStorage();
  if (!storage) return null;
  try {
    const raw = storage.getItem(REFRESH_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredRefresh>;
    return typeof parsed.token === 'string' && parsed.token.length > 0 ? parsed.token : null;
  } catch {
    return null;
  }
}

function writeStoredRefresh(token: string): void {
  const storage = refreshStorage();
  if (!storage) return;
  try {
    const stored: StoredRefresh = { token, updatedAt: Date.now() };
    storage.setItem(REFRESH_KEY, JSON.stringify(stored));
  } catch {
    // 写失败（配额/禁用）：内存 access 仍可使用，下次刷新再尝试
  }
}

function removeStoredRefresh(): void {
  const storage = refreshStorage();
  if (!storage) return;
  try {
    storage.removeItem(REFRESH_KEY);
  } catch {
    // ignore
  }
}

/* ---------------------------------------------------------------- 会话结束原因（跨标签页） */

function writeSessionEndMarker(reason: SessionEndReason): void {
  const storage = refreshStorage();
  if (!storage) return;
  try {
    const marker: StoredSessionEnd = { reason, at: Date.now() };
    storage.setItem(SESSION_END_KEY, JSON.stringify(marker));
  } catch {
    // ignore
  }
}

function readSessionEndMarker(): SessionEndReason | null {
  const storage = refreshStorage();
  if (!storage) return null;
  try {
    const raw = storage.getItem(SESSION_END_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as { reason?: unknown };
    return parsed.reason === 'logout' || parsed.reason === 'refresh-failed' ? parsed.reason : null;
  } catch {
    return null;
  }
}

function clearSessionEndMarker(): void {
  const storage = refreshStorage();
  if (!storage) return;
  try {
    storage.removeItem(SESSION_END_KEY);
  } catch {
    // ignore
  }
}

/* ---------------------------------------------------------------- 跨标签页互斥 */

function readLease(): StoredLease | null {
  try {
    if (typeof localStorage === 'undefined') return null;
    const raw = localStorage.getItem(LEASE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredLease>;
    if (typeof parsed.tabId !== 'string' || typeof parsed.expiresAt !== 'number') return null;
    return { tabId: parsed.tabId, expiresAt: parsed.expiresAt };
  } catch {
    return null;
  }
}

function tryAcquireLease(): boolean {
  if (typeof localStorage === 'undefined') return false;
  try {
    const now = Date.now();
    const current = readLease();
    if (current && current.tabId !== tabId && current.expiresAt > now) return false;
    const lease: StoredLease = { tabId, expiresAt: now + LEASE_TTL_MS };
    localStorage.setItem(LEASE_KEY, JSON.stringify(lease));
    return readLease()?.tabId === tabId;
  } catch {
    return false;
  }
}

function releaseLease(): void {
  try {
    if (typeof localStorage !== 'undefined' && readLease()?.tabId === tabId) {
      localStorage.removeItem(LEASE_KEY);
    }
  } catch {
    // ignore
  }
}

async function withRefreshLock<T>(task: () => Promise<T>): Promise<T> {
  const lockManager = typeof navigator !== 'undefined' ? navigator.locks : undefined;
  if (lockManager && typeof lockManager.request === 'function') {
    return lockManager.request(REFRESH_LOCK_NAME, () => task());
  }
  // Web Locks 不可用：localStorage 租约锁（设计 §3.4 规则 8）；单标签页降级模式无需互斥
  if (!isRefreshStorageShared()) return task();
  const deadline = Date.now() + LEASE_WAIT_TIMEOUT_MS;
  while (!tryAcquireLease()) {
    if (Date.now() > deadline) {
      throw new ApiError({
        status: 0,
        code: 'REFRESH_LOCK_TIMEOUT',
        message: tFor(getCurrentLocale(), 'session.refreshTimeout'),
      });
    }
    await delay(LEASE_POLL_MS);
  }
  try {
    return await task();
  } finally {
    releaseLease();
  }
}

/* ---------------------------------------------------------------- BroadcastChannel 协调 */

function applyAccess(access: AccessToken): void {
  memory.access = access;
  clearSessionEndMarker();
  snapshot = { accessToken: access.token, expiresAt: access.expiresAt, endReason: null };
  notifyListeners();
  accessWaiters.forEach((resolve) => resolve(access));
  accessWaiters.clear();
}

function applySessionEnd(reason: SessionEndReason): void {
  memory.access = null;
  snapshot = { accessToken: null, expiresAt: null, endReason: reason };
  notifyListeners();
}

function handleMessage(raw: unknown): void {
  if (!isRecord(raw)) return;
  if (raw.type === 'auth:access') {
    const token = raw.token;
    const expiresAt = raw.expiresAt;
    if (typeof token === 'string' && typeof expiresAt === 'number') {
      applyAccess({ token, expiresAt });
    }
    return;
  }
  if (raw.type === 'auth:logout') {
    applySessionEnd('logout');
    return;
  }
  if (raw.type === 'auth:refresh-failed') {
    applySessionEnd('refresh-failed');
    return;
  }
  if (raw.type === 'auth:who-has-token') {
    const current = memory.access;
    if (current && current.expiresAt > Date.now()) {
      postMessage({ type: 'auth:access', token: current.token, expiresAt: current.expiresAt });
    }
  }
}

function getChannel(): BroadcastChannel | null {
  if (channel !== undefined) return channel;
  try {
    channel =
      typeof BroadcastChannel === 'function' ? new BroadcastChannel(AUTH_CHANNEL_NAME) : null;
  } catch {
    channel = null;
  }
  if (channel) {
    channel.onmessage = (event: MessageEvent) => handleMessage(event.data as unknown);
  }
  return channel;
}

function postMessage(message: AuthMessage): void {
  try {
    getChannel()?.postMessage(message);
  } catch {
    // 广播失败不影响本页状态
  }
}

function waitForAccessBroadcast(timeoutMs: number): Promise<AccessToken | null> {
  return new Promise((resolve) => {
    let settled = false;
    const onAccess = (access: AccessToken) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      accessWaiters.delete(onAccess);
      resolve(access);
    };
    const timer: ReturnType<typeof setTimeout> = setTimeout(() => {
      if (settled) return;
      settled = true;
      accessWaiters.delete(onAccess);
      resolve(null);
    }, timeoutMs);
    accessWaiters.add(onAccess);
  });
}

/* ---------------------------------------------------------------- 刷新 */

async function requestRefresh(refreshToken: string): Promise<TokenResponsePayload> {
  let response: Response;
  try {
    response = await fetch(apiUrl('/auth/refresh'), {
      method: 'POST',
      headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
      credentials: 'same-origin',
    });
  } catch {
    throw new ApiError({
      status: 0,
      code: NETWORK_ERROR_CODE,
      message: problemMessage(NETWORK_ERROR_CODE, 0),
    });
  }
  if (!response.ok) {
    let payload: unknown;
    try {
      payload = await response.json();
    } catch {
      payload = undefined;
    }
    const problem = toProblemDetail(payload);
    throw new ApiError({
      status: response.status,
      code: problem?.code ?? `HTTP_${response.status}`,
      message: problemMessage(problem?.code, response.status, problem?.detail),
      detail: problem?.detail,
      body: payload,
    });
  }
  const payload = (await response.json()) as Partial<TokenResponsePayload>;
  if (
    typeof payload.accessToken !== 'string' ||
    payload.accessToken.length === 0 ||
    typeof payload.refreshToken !== 'string' ||
    payload.refreshToken.length === 0 ||
    typeof payload.expiresIn !== 'number' ||
    !Number.isFinite(payload.expiresIn)
  ) {
    throw new ApiError({
      status: 502,
      code: 'INVALID_REFRESH_RESPONSE',
      message: tFor(getCurrentLocale(), 'session.invalidResponse'),
    });
  }
  return payload as TokenResponsePayload;
}

async function performRefresh(startedWith: string): Promise<AccessToken | null> {
  try {
    return await withRefreshLock(async () => {
      const current = readStoredRefresh();
      if (!current) {
        applySessionEnd('refresh-failed');
        return null;
      }
      if (current !== startedWith) {
        // 其它标签页已轮换：不调用 /auth/refresh（避免旧 refresh 重放触发族撤销），
        // 等它广播新 access（设计 §3.4 转换规则 2）。
        const shared = await waitForAccessBroadcast(ROTATED_ACCESS_WAIT_MS);
        if (shared) return shared;
        throw new RefreshSupersededError();
      }
      const payload = await requestRefresh(current);
      writeStoredRefresh(payload.refreshToken);
      const next: AccessToken = {
        token: payload.accessToken,
        expiresAt: Date.now() + payload.expiresIn * 1000,
      };
      applyAccess(next);
      postMessage({ type: 'auth:access', token: next.token, expiresAt: next.expiresAt });
      return next;
    });
  } catch (error) {
    if (!(error instanceof RefreshSupersededError)) {
      endSession('refresh-failed');
    }
    throw error;
  }
}

/**
 * 刷新 access（单飞）。返回新的 access；没有 refresh token 时返回 null。
 * 失败（401/重放检测/网络异常）时按设计清会话并广播，异常向上抛。
 */
export function refreshAccessToken(): Promise<AccessToken | null> {
  if (refreshPromise) return refreshPromise;
  const startedWith = readStoredRefresh();
  if (!startedWith) {
    memory.access = null;
    snapshot = { accessToken: null, expiresAt: null, endReason: null };
    notifyListeners();
    return Promise.resolve(null);
  }
  refreshPromise = performRefresh(startedWith).finally(() => {
    refreshPromise = null;
  });
  return refreshPromise;
}

/** 取可用 access：剩余 <30s 时先刷新（单飞）；失败返回 null，由 401 流程兜底。 */
export async function getAccessToken(): Promise<string | null> {
  const current = memory.access;
  if (current && current.expiresAt - Date.now() > PROACTIVE_REFRESH_WINDOW_MS) {
    return current.token;
  }
  if (!readStoredRefresh()) {
    return current && current.expiresAt > Date.now() ? current.token : null;
  }
  try {
    const refreshed = await refreshAccessToken();
    return refreshed?.token ?? null;
  } catch {
    return null;
  }
}

/** 同步读取内存中的 access（仅调试/测试/F1 展示用，不触发刷新）。 */
export function peekAccessToken(): string | null {
  return memory.access?.token ?? null;
}

/* ---------------------------------------------------------------- 会话生命周期 */

/** 登录 / 刷新成功后写入会话：access 进内存，refresh 进共享存储。 */
export function setSession(payload: TokenResponsePayload): void {
  if (
    typeof payload.accessToken !== 'string' ||
    payload.accessToken.length === 0 ||
    typeof payload.refreshToken !== 'string' ||
    payload.refreshToken.length === 0 ||
    typeof payload.expiresIn !== 'number' ||
    !Number.isFinite(payload.expiresIn)
  ) {
    throw new Error('setSession: token payload is invalid');
  }
  writeStoredRefresh(payload.refreshToken);
  applyAccess({
    token: payload.accessToken,
    expiresAt: Date.now() + payload.expiresIn * 1000,
  });
}

/**
 * 会话结束（内部）：写结束原因标记（供其它标签页从 storage 事件判断原因）→ 清 refresh →
 * 广播 auth:logout / auth:refresh-failed → 更新快照（endReason 由 UI 处理并 consume）。
 */
function endSession(reason: SessionEndReason): void {
  memory.access = null;
  writeSessionEndMarker(reason);
  removeStoredRefresh();
  postMessage({ type: reason === 'logout' ? 'auth:logout' : 'auth:refresh-failed' });
  snapshot = { accessToken: null, expiresAt: null, endReason: reason };
  notifyListeners();
}

/** 清会话并广播（登出当前浏览器全部标签页；其它设备会话由后端语义决定）。 */
export function clearSession(reason: SessionEndReason = 'logout'): void {
  endSession(reason);
}

/**
 * 登出（设计 §3.4 规则 6）：在刷新锁内取当前 refresh → POST /auth/logout（失败忽略，只由本标签页调用一次）
 * → 清 refresh/access → 广播 logout → 所有标签页回 /login。
 */
export async function logoutCurrentBrowser(): Promise<void> {
  try {
    await withRefreshLock(async () => {
      const refresh = readStoredRefresh();
      if (!refresh) return;
      try {
        await fetch(apiUrl('/auth/logout'), {
          method: 'POST',
          headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken: refresh }),
          credentials: 'same-origin',
        });
      } catch {
        // 登出接口失败也继续清本地会话（设计 §3.4 规则 6）
      }
    });
  } catch {
    // 锁超时等异常：仍然清本地会话
  }
  endSession('logout');
}

/**
 * 新标签页 / 刷新页面 / 冷启动时恢复会话（设计 §3.4 转换规则 3）：
 * 1) 先向存活标签页借 access（who-has-token?，等 200–300ms）；
 * 2) 借不到再进锁刷新恢复；失败清会话返回 null（endReason=refresh-failed 由 RootLayout 处理）。
 */
export async function restoreSession(): Promise<AccessToken | null> {
  const current = memory.access;
  if (current && current.expiresAt - Date.now() > PROACTIVE_REFRESH_WINDOW_MS) return current;
  if (!readStoredRefresh()) return null;
  postMessage({ type: 'auth:who-has-token' });
  const shared = await waitForAccessBroadcast(BORROW_ACCESS_WAIT_MS);
  if (shared) return shared;
  try {
    return await refreshAccessToken();
  } catch {
    return null;
  }
}

/** 注册跨标签页监听（BroadcastChannel + storage 事件）。幂等；应用启动时调用一次。 */
export function initSessionSync(): void {
  getChannel();
  if (syncInstalled || typeof window === 'undefined') return;
  syncInstalled = true;
  window.addEventListener('storage', (event: StorageEvent) => {
    if (event.key !== REFRESH_KEY) return;
    if (event.newValue === null) {
      // 其它标签页登出 / 会话失效：本页也清内存 access（原因从共享标记读取）
      applySessionEnd(readSessionEndMarker() ?? 'refresh-failed');
    }
  });
}

/* ---------------------------------------------------------------- React 集成 */

export function getSessionSnapshot(): SessionSnapshot {
  return snapshot;
}

/** 订阅会话变化（配合 useSyncExternalStore；监听器在快照变化时被调用）。 */
export function subscribeSession(listener: SessionListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/** UI 处理完会话结束事件后调用（一次性事件语义；不会重复触发跳转/提示）。 */
export function consumeSessionEnd(): void {
  if (snapshot.endReason === null) return;
  snapshot = { ...snapshot, endReason: null };
  notifyListeners();
}
