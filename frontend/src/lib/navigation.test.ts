import { describe, expect, it } from 'vitest';
import { buildLoginPath, isPublicPath, sanitizeNextPath } from './navigation';

describe('navigation：next 白名单与公开路径', () => {
  it('保留站内相对路径（含 query）', () => {
    expect(sanitizeNextPath('/w/ws-1/campaigns?tab=ad-groups')).toBe(
      '/w/ws-1/campaigns?tab=ad-groups',
    );
    expect(sanitizeNextPath('/w/ws-1')).toBe('/w/ws-1');
  });

  it('拒绝开放重定向与非站内目标', () => {
    expect(sanitizeNextPath('https://evil.example/')).toBe('/');
    expect(sanitizeNextPath('//evil.example/')).toBe('/');
    expect(sanitizeNextPath('/\\evil.example')).toBe('/');
    expect(sanitizeNextPath('javascript:alert(1)')).toBe('/');
    expect(sanitizeNextPath('login')).toBe('/');
    expect(sanitizeNextPath('/w/ws-1\r\nSet-Cookie: x')).toBe('/');
  });

  it('指向认证页或空值 → 回退 /（避免登录循环）', () => {
    expect(sanitizeNextPath('/login')).toBe('/');
    expect(sanitizeNextPath('/login?next=%2Fw%2Fx')).toBe('/');
    expect(sanitizeNextPath('/register')).toBe('/');
    expect(sanitizeNextPath('/verify-email?token=x')).toBe('/');
    expect(sanitizeNextPath(null)).toBe('/');
    expect(sanitizeNextPath('')).toBe('/');
    expect(sanitizeNextPath(`/${'a'.repeat(3000)}`)).toBe('/');
  });

  it('buildLoginPath / isPublicPath', () => {
    expect(buildLoginPath('/w/ws-1')).toBe('/login?next=%2Fw%2Fws-1');
    expect(buildLoginPath('/')).toBe('/login');
    expect(buildLoginPath('https://evil.example')).toBe('/login');
    expect(isPublicPath('/login')).toBe(true);
    expect(isPublicPath('/register')).toBe(true);
    expect(isPublicPath('/verify-email')).toBe(true);
    expect(isPublicPath('/w/ws-1')).toBe(false);
    expect(isPublicPath('/forbidden')).toBe(false);
  });
});
