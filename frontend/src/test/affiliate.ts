import { http, HttpResponse } from 'msw';
import { setSession } from '@/api/session';
import { ACCESS_TOKEN, API_BASE, OWNER_PERMISSIONS, REFRESH_TOKEN } from '@/test/msw/handlers';
import { server } from '@/test/msw/server';

/** 4.3 页面测试辅助：以 OWNER 会话（登录成功后的内存/refresh 状态）直接进入受保护路由。 */
export function signInOwner(): void {
  setSession({ accessToken: ACCESS_TOKEN, expiresIn: 900, refreshToken: REFRESH_TOKEN });
}

/** 去掉某个权限码的 OWNER 权限集（构造 ADMIN / 自定义权限的契约测试场景；不是角色→权限映射）。 */
export function permissionsWithout(...permissions: string[]): string[] {
  return OWNER_PERMISSIONS.filter((permission) => !permissions.includes(permission));
}

/** 覆盖某 ws 的 G1 权限上下文（用例内 server.use，afterEach resetHandlers 复原）。 */
export function overrideWorkspaceMe(
  workspaceId: string,
  permissions: string[],
  roleCodes: string[] = ['CUSTOM'],
): void {
  server.use(
    http.get(`${API_BASE}/workspaces/${workspaceId}/me`, () =>
      HttpResponse.json({ workspaceId, membershipStatus: 'ACTIVE', roleCodes, permissions }),
    ),
  );
}
