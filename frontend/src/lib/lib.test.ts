import { describe, expect, it } from 'vitest';
import { createQueryClient, shouldRetryQuery } from '@/app/query-client';
import { ApiError } from '@/api/problem';
import { readEnv } from './env';
import { queryKeys, wsKey } from './queryKeys';

describe('env', () => {
  it('缺省值：apiBase=/api/v1、appName=AffiliateOS、模块开关全关', () => {
    expect(readEnv({})).toEqual({
      apiBase: '/api/v1',
      appName: 'AffiliateOS',
      featureFlags: { tracking: false, analytics: false, commission: false },
    });
  });

  it('读取 VITE_* 并去掉末尾斜杠；开关只认 true/1', () => {
    const env = readEnv({
      VITE_API_BASE: 'https://console.example.com/api/v1/',
      VITE_APP_NAME: 'Acme Console',
      VITE_FEATURE_TRACKING: 'true',
      VITE_FEATURE_ANALYTICS: '1',
      VITE_FEATURE_COMMISSION: 'yes',
    });
    expect(env.apiBase).toBe('https://console.example.com/api/v1');
    expect(env.appName).toBe('Acme Console');
    expect(env.featureFlags).toEqual({ tracking: true, analytics: true, commission: false });
  });
});

describe('query keys', () => {
  it('workspace 作用域 key 一律以 [ws, workspaceId, ...] 开头（P1-1）', () => {
    expect(queryKeys.me('ws-1')).toEqual(['ws', 'ws-1', 'me']);
    expect(wsKey('ws-1', 'campaigns', 'list')).toEqual(['ws', 'ws-1', 'campaigns', 'list']);
    expect(queryKeys.workspace('ws-1')).toEqual(['ws', 'ws-1']);
    expect(queryKeys.workspaces()).toEqual(['workspaces']);
    expect(queryKeys.authMe()).toEqual(['auth', 'me']);
  });
});

describe('query client defaults', () => {
  it('查询重试：仅网络错误/5xx 重试 1 次；4xx（含 403）不重试；写请求不自动重试', () => {
    const client = createQueryClient();
    const queryDefaults = client.getDefaultOptions().queries;
    const mutationDefaults = client.getDefaultOptions().mutations;

    const retry = queryDefaults?.retry as (failureCount: number, error: unknown) => boolean;
    expect(typeof retry).toBe('function');
    expect(
      retry(0, new ApiError({ status: 403, code: 'WORKSPACE_ACCESS_DENIED', message: 'x' })),
    ).toBe(false);
    expect(retry(0, new ApiError({ status: 404, code: 'NOT_FOUND', message: 'x' }))).toBe(false);
    expect(retry(0, new ApiError({ status: 0, code: 'NETWORK_ERROR', message: 'x' }))).toBe(true);
    expect(
      retry(0, new ApiError({ status: 500, code: 'INTERNAL_SERVER_ERROR', message: 'x' })),
    ).toBe(true);
    expect(retry(1, new ApiError({ status: 0, code: 'NETWORK_ERROR', message: 'x' }))).toBe(false);

    expect(shouldRetryQuery(0, new Error('boom'))).toBe(true);
    expect(queryDefaults?.refetchOnWindowFocus).toBe(false);
    expect(mutationDefaults?.retry).toBe(false);
  });
});
