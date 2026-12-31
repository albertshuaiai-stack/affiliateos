import type { MessageKey } from '@/i18n';

/** Dashboard「首跑清单」5 步判定（纯函数；依据小产 v0.3：不做业务写、不模拟回执、不新增 API）。 */
export type FirstRunStepKey = 'account' | 'offer' | 'campaign' | 'launch' | 'data';
export type FirstRunStepState = 'done' | 'todo' | 'pending' | 'error';

export interface FirstRunStepDef {
  key: FirstRunStepKey;
  titleKey: MessageKey;
  descriptionKey: MessageKey;
  /** 未完成时的提示文案（空态） */
  hintKey: MessageKey;
}

export const FIRST_RUN_STEPS: FirstRunStepDef[] = [
  {
    key: 'account',
    titleKey: 'firstRun.step.account.title',
    descriptionKey: 'firstRun.step.account.desc',
    hintKey: 'firstRun.step.account.hint',
  },
  {
    key: 'offer',
    titleKey: 'firstRun.step.offer.title',
    descriptionKey: 'firstRun.step.offer.desc',
    hintKey: 'firstRun.step.offer.hint',
  },
  {
    key: 'campaign',
    titleKey: 'firstRun.step.campaign.title',
    descriptionKey: 'firstRun.step.campaign.desc',
    hintKey: 'firstRun.step.campaign.hint',
  },
  {
    key: 'launch',
    titleKey: 'firstRun.step.launch.title',
    descriptionKey: 'firstRun.step.launch.desc',
    hintKey: 'firstRun.step.launch.hint',
  },
  {
    key: 'data',
    titleKey: 'firstRun.step.data.title',
    descriptionKey: 'firstRun.step.data.desc',
    hintKey: 'firstRun.step.data.hint',
  },
];

export interface FirstRunInput {
  networkAccounts?: { status: string; credentialStatus: string }[] | null;
  offers?: { status: string }[] | null;
  campaigns?: { id: string; status: string }[] | null;
  trafficSourceAccounts?: { status: string; trafficSource?: string }[] | null;
  /** 各 Campaign 的 Launch Task 聚合（campaignId + status） */
  launchTasks?: { campaignId: string; status: string }[] | null;
  /** 接口失败标记（该步 → 暂时无法检查） */
  failed?: Partial<Record<'account' | 'offer' | 'campaign' | 'launch', boolean>>;
  /** 无 campaigns:manage（只读成员）：第 4 步不请求流量源账号，显示「由管理员完成」 */
  canManageLaunch?: boolean;
  /** 数据接口是否就绪（4.6.4 / 4.10；未就绪 → 稍后开放，不算失败） */
  conversionsReady?: boolean;
  analyticsReady?: boolean;
  conversionsCount?: number;
}

export interface FirstRunResult {
  steps: Record<FirstRunStepKey, FirstRunStepState>;
  completed: number;
  total: 5;
  /** 首个未完成步骤（高亮「当前」）；全部完成 → null */
  currentStep: FirstRunStepKey | null;
  /** 是否有失败/终止的 Launch Task（→ 给出「查看任务」链接） */
  failedLaunchCampaignId: string | null;
}

export function evaluateFirstRun(input: FirstRunInput): FirstRunResult {
  const failed = input.failed ?? {};
  const steps: Record<FirstRunStepKey, FirstRunStepState> = {
    account: 'error',
    offer: 'error',
    campaign: 'error',
    launch: 'error',
    data: 'pending',
  };

  if (failed.account) steps.account = 'error';
  else if (Array.isArray(input.networkAccounts)) {
    steps.account = input.networkAccounts.some(
      (item) => item.status === 'ACTIVE' && item.credentialStatus === 'CONFIGURED',
    )
      ? 'done'
      : 'todo';
  }

  if (failed.offer) steps.offer = 'error';
  else if (Array.isArray(input.offers)) {
    steps.offer = input.offers.some((item) => item.status === 'ACTIVE') ? 'done' : 'todo';
  }

  if (failed.campaign) steps.campaign = 'error';
  else if (Array.isArray(input.campaigns)) {
    steps.campaign = input.campaigns.some((item) => item.status !== 'ARCHIVED') ? 'done' : 'todo';
  }

  const tasks = Array.isArray(input.launchTasks) ? input.launchTasks : null;
  const failedLaunch =
    tasks?.find((task) => task.status === 'FAILED' || task.status === 'DEAD') ?? null;
  if (input.canManageLaunch === false) {
    // 只读成员不能读取流量源账号（需管理权限）：该步不判定为失败，提示由管理员完成
    steps.launch = 'todo';
  } else if (failed.launch) steps.launch = 'error';
  else if (Array.isArray(input.trafficSourceAccounts) && tasks !== null) {
    const hasActiveSource = input.trafficSourceAccounts.some((item) => item.status === 'ACTIVE');
    steps.launch = hasActiveSource && tasks.length > 0 ? 'done' : 'todo';
  }

  const conversionsReady = input.conversionsReady === true;
  const analyticsReady = input.analyticsReady === true;
  if (!conversionsReady && !analyticsReady) {
    steps.data = 'pending';
  } else {
    steps.data = conversionsReady && (input.conversionsCount ?? 0) > 0 ? 'done' : 'todo';
  }

  const keys: FirstRunStepKey[] = ['account', 'offer', 'campaign', 'launch', 'data'];
  const completed = keys.filter((key) => steps[key] === 'done').length;
  const currentStep = keys.find((key) => steps[key] !== 'done') ?? null;
  return {
    steps,
    completed,
    total: 5,
    currentStep,
    failedLaunchCampaignId: failedLaunch?.campaignId ?? null,
  };
}
