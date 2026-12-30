import { afterEach, describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { signInOwner } from '@/test/affiliate';
import { renderApp } from '@/test/render-app';
import { resetAuthState } from '@/test/reset-auth';

afterEach(() => {
  resetAuthState();
});

describe('Dashboard 首跑清单（/w/:ws 与 /w/:ws/dashboard 同页）', () => {
  it('OWNER：fixture 数据下 4/5（前 4 步完成，第 5 步稍后开放），按钮指向设计路由', async () => {
    signInOwner();
    renderApp(['/w/ws-1/dashboard']);
    expect(await screen.findByRole('heading', { name: '首跑清单' })).toBeInTheDocument();
    expect(await screen.findByText('4/5 已完成')).toBeInTheDocument();
    expect(screen.getByText('稍后开放')).toBeInTheDocument();
    expect(screen.getByRole('progressbar', { name: '首跑进度' })).toHaveAttribute(
      'aria-valuenow',
      '4',
    );
    expect(screen.getByRole('link', { name: '配置流量源' }).getAttribute('href')).toBe(
      '/w/ws-1/settings/integrations#traffic-source-accounts',
    );
    expect(screen.getByRole('link', { name: '创建 Launch Task' }).getAttribute('href')).toBe(
      '/w/ws-1/campaigns/camp-1?tab=launch-tasks',
    );
  });

  it('MEMBER（只读）：可见进度 3/5，无操作按钮，提示由管理员完成', async () => {
    signInOwner();
    renderApp(['/w/ws-2']);
    expect(await screen.findByText('3/5 已完成')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '首跑清单' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: '去配置' })).toBeNull();
    expect(screen.queryByRole('link', { name: '配置流量源' })).toBeNull();
    expect(screen.getAllByText('由管理员完成').length).toBeGreaterThan(0);
  });

  it('首页 /w/:ws 与 /dashboard 渲染同一页（含首跑清单）', async () => {
    signInOwner();
    renderApp(['/w/ws-1']);
    expect(await screen.findByRole('heading', { name: '首跑清单' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /欢迎回来/ })).toBeInTheDocument();
  });
});
