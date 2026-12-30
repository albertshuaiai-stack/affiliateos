import { describe, expect, it } from 'vitest';
import { evaluateFirstRun } from './firstRun';

describe('首跑清单判定（5 步）', () => {
  it('空数据（新工作区）→ 0/5，当前步骤=账号，第 5 步稍后开放（待定非失败）', () => {
    const result = evaluateFirstRun({
      networkAccounts: [],
      offers: [],
      campaigns: [],
      trafficSourceAccounts: [],
      launchTasks: [],
      canManageLaunch: true,
    });
    expect(result.completed).toBe(0);
    expect(result.steps).toEqual({
      account: 'todo',
      offer: 'todo',
      campaign: 'todo',
      launch: 'todo',
      data: 'pending',
    });
    expect(result.currentStep).toBe('account');
  });

  it('逐步补数据 → 1/5 … 4/5；第 5 步数据接口未就绪不算失败', () => {
    const base = { canManageLaunch: true, conversionsReady: false, analyticsReady: false };
    const one = evaluateFirstRun({
      ...base,
      networkAccounts: [{ status: 'ACTIVE', credentialStatus: 'CONFIGURED' }],
      offers: [],
      campaigns: [],
      trafficSourceAccounts: [],
      launchTasks: [],
    });
    expect(one.completed).toBe(1);
    expect(one.steps.account).toBe('done');

    // 账号：需 ACTIVE + 凭证 CONFIGURED
    expect(
      evaluateFirstRun({
        ...base,
        networkAccounts: [
          { status: 'ACTIVE', credentialStatus: 'NOT_CONFIGURED' },
          { status: 'DISABLED', credentialStatus: 'CONFIGURED' },
        ],
        offers: [],
        campaigns: [],
        trafficSourceAccounts: [],
        launchTasks: [],
      }).steps.account,
    ).toBe('todo');

    // Offer 需 ACTIVE；Campaign 需非 ARCHIVED
    expect(
      evaluateFirstRun({
        ...base,
        networkAccounts: [{ status: 'ACTIVE', credentialStatus: 'CONFIGURED' }],
        offers: [{ status: 'PAUSED' }],
        campaigns: [{ id: 'c1', status: 'ARCHIVED' }],
        trafficSourceAccounts: [],
        launchTasks: [],
      }).steps,
    ).toMatchObject({ offer: 'todo', campaign: 'todo' });

    const four = evaluateFirstRun({
      ...base,
      networkAccounts: [{ status: 'ACTIVE', credentialStatus: 'CONFIGURED' }],
      offers: [{ status: 'ACTIVE' }],
      campaigns: [{ id: 'c1', status: 'DRAFT' }],
      trafficSourceAccounts: [{ status: 'ACTIVE' }],
      launchTasks: [{ campaignId: 'c1', status: 'QUEUED' }],
    });
    expect(four.completed).toBe(4);
    expect(four.steps.data).toBe('pending');
    expect(four.currentStep).toBe('data');
  });

  it('第 4 步：有流量源无任务 → 未完成；不要求 SUCCEEDED；任务失败 → 给查看链接', () => {
    expect(
      evaluateFirstRun({
        networkAccounts: [],
        offers: [],
        campaigns: [{ id: 'c1', status: 'DRAFT' }],
        trafficSourceAccounts: [{ status: 'ACTIVE' }],
        launchTasks: [],
      }).steps.launch,
    ).toBe('todo');
    // 仅 REVOKED 流量源 → 不算完成
    expect(
      evaluateFirstRun({
        networkAccounts: [],
        offers: [],
        campaigns: [{ id: 'c1', status: 'DRAFT' }],
        trafficSourceAccounts: [{ status: 'REVOKED' }],
        launchTasks: [{ campaignId: 'c1', status: 'QUEUED' }],
      }).steps.launch,
    ).toBe('todo');
    // QUEUED 即算完成（不要求 SUCCEEDED）
    expect(
      evaluateFirstRun({
        networkAccounts: [],
        offers: [],
        campaigns: [{ id: 'c1', status: 'DRAFT' }],
        trafficSourceAccounts: [{ status: 'ACTIVE' }],
        launchTasks: [{ campaignId: 'c1', status: 'QUEUED' }],
      }).steps.launch,
    ).toBe('done');
    const failed = evaluateFirstRun({
      networkAccounts: [],
      offers: [],
      campaigns: [{ id: 'c1', status: 'DRAFT' }],
      trafficSourceAccounts: [{ status: 'ACTIVE' }],
      launchTasks: [{ campaignId: 'c9', status: 'FAILED' }],
    });
    expect(failed.steps.launch).toBe('done');
    expect(failed.failedLaunchCampaignId).toBe('c9');
  });

  it('接口失败 → 该步「暂时无法检查」（不影响其他步）', () => {
    const result = evaluateFirstRun({
      networkAccounts: [],
      offers: undefined,
      campaigns: [],
      trafficSourceAccounts: undefined,
      launchTasks: undefined,
      failed: { offer: true, launch: true },
    });
    expect(result.steps.offer).toBe('error');
    expect(result.steps.launch).toBe('error');
    expect(result.steps.account).toBe('todo');
    expect(result.steps.data).toBe('pending');
    expect(result.completed).toBe(0);
  });

  it('无写权限（只读成员）：第 4 步不判失败（由管理员完成），其余仍可判定', () => {
    const result = evaluateFirstRun({
      networkAccounts: [{ status: 'ACTIVE', credentialStatus: 'CONFIGURED' }],
      offers: [{ status: 'ACTIVE' }],
      campaigns: [{ id: 'c1', status: 'ACTIVE' }],
      canManageLaunch: false,
    });
    expect(result.steps).toMatchObject({
      account: 'done',
      offer: 'done',
      campaign: 'done',
      launch: 'todo',
      data: 'pending',
    });
    expect(result.completed).toBe(3);
  });

  it('第 5 步：数据接口就绪且有数据 → done；就绪但无数据 → todo', () => {
    expect(
      evaluateFirstRun({
        networkAccounts: [],
        offers: [],
        campaigns: [],
        trafficSourceAccounts: [],
        launchTasks: [],
        conversionsReady: true,
        conversionsCount: 1,
      }).steps.data,
    ).toBe('done');
    expect(
      evaluateFirstRun({
        networkAccounts: [],
        offers: [],
        campaigns: [],
        trafficSourceAccounts: [],
        launchTasks: [],
        conversionsReady: true,
        conversionsCount: 0,
      }).steps.data,
    ).toBe('todo');
  });
});
