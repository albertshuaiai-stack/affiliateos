/**
 * i18n 本地存储（小产需求 L2：localStorage["ao.lang"]；不可用时降级 sessionStorage → 内存）。
 * 仅存语言/时区偏好（非敏感）；不存 token/secret。
 */
const memory = new Map<string, string>();
let persistent = true;

export function readStored(key: string): string | null {
  if (typeof window === 'undefined') return memory.get(key) ?? null;
  try {
    const value = window.localStorage.getItem(key);
    if (value !== null) return value;
  } catch {
    persistent = false;
  }
  try {
    return window.sessionStorage.getItem(key);
  } catch {
    return memory.get(key) ?? null;
  }
}

export function writeStored(key: string, value: string | null): void {
  if (typeof window === 'undefined') {
    if (value === null) memory.delete(key);
    else memory.set(key, value);
    return;
  }
  if (value === null) {
    try {
      window.localStorage.removeItem(key);
      window.sessionStorage.removeItem(key);
    } catch {
      memory.delete(key);
    }
    return;
  }
  try {
    window.localStorage.setItem(key, value);
    persistent = true;
    // 双源一致：localStorage 写成功后清掉可能残留的 sessionStorage 副本（避免清掉 local 后读到陈旧值）
    try {
      window.sessionStorage.removeItem(key);
    } catch {
      // ignore
    }
    return;
  } catch {
    persistent = false;
  }
  try {
    window.sessionStorage.setItem(key, value);
    return;
  } catch {
    memory.set(key, value);
  }
}

/** 是否写入到了 localStorage（false = 仅 sessionStorage/内存；跨标签不可共享）。 */
export function isLocaleStoragePersistent(): boolean {
  return persistent;
}
