import { useSyncExternalStore } from 'react';
import { getSessionSnapshot, subscribeSession, type SessionSnapshot } from '@/api/session';

/** 订阅会话快照（accessToken / endReason）；会话模块是唯一真相，组件不缓存 token。 */
export function useSession(): SessionSnapshot {
  return useSyncExternalStore(subscribeSession, getSessionSnapshot, getSessionSnapshot);
}
