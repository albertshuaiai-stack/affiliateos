import { getCurrentLocale } from './index';

/**
 * 表单校验消息本地化（i18n v1.4）：schemas 的 message 以中文为源（zh 原样返回，既有测试不变）；
 * en 时在 resolver 层按规则/精确表翻译（不改 schemas 的 zh 源，避免破坏 zh 单测与直接 safeParse 断言）。
 * 支持：精确表 + 少量模板规则（requiredText/optionalText 等生成的 `请输入X` / `X 最多 N 个字符`）。
 */
const EXACT: Record<string, string> = {
  // auth
  请输入邮箱: 'Enter your email',
  邮箱过长: 'Email is too long',
  邮箱格式不正确: 'Invalid email format',
  请输入密码: 'Enter your password',
  密码过长: 'Password is too long',
  '显示名称至少 2 个字符': 'Display name must be at least 2 characters',
  '显示名称最多 120 个字符': 'Display name can be at most 120 characters',
  '密码至少 12 个字符': 'Password must be at least 12 characters',
  '密码最多 72 个字符': 'Password can be at most 72 characters',
  '工作区名称最多 120 个字符': 'Workspace name can be at most 120 characters',
  请输入工作区名称: 'Enter a workspace name',
  // affiliate
  请选择平台: 'Select a network',
  请选择平台账号: 'Select a network account',
  '请选择 Program': 'Select a Program',
  '最多 50 个国家': 'At most 50 countries',
  '国家必须为 2 位 ISO 代码（如 US、GB），用逗号分隔':
    'Countries must be 2-letter ISO codes (e.g. US, GB), comma separated',
  '币种必须为 3 位 ISO-4217 代码': 'Currency must be a 3-letter ISO-4217 code',
  'Landing URL 不能包含固定点击标识（gclid/clickid）':
    'Landing URL must not contain fixed click identifiers (gclid/clickid)',
  'Tracking URL 不能包含固定点击标识（gclid/clickid）':
    'Tracking URL must not contain fixed click identifiers (gclid/clickid)',
  'Tracking URL 不能包含 subid/sub2id 参数或占位符':
    'Tracking URL must not contain subid/sub2id parameters or placeholders',
  请输入起始金额: 'Enter the from amount',
  请输入费率: 'Enter a rate',
  '生效日期格式应为 YYYY-MM-DD': 'Effective date must be YYYY-MM-DD',
  '阶梯最多 20 档': 'At most 20 tiers',
  '结束日期格式应为 YYYY-MM-DD': 'End date must be YYYY-MM-DD',
  结束日期不能早于生效日期: 'End date cannot be earlier than the effective date',
  阶梯规则不能填写费率: 'Tiered rules must not set a rate',
  '阶梯规则至少需要 1 档': 'A tiered rule needs at least 1 tier',
  '起始金额必须 ≥ 0 且最多 6 位小数': 'From amount must be ≥ 0 with at most 6 decimals',
  只有最后一档可以留空结束金额: 'Only the last tier may leave the end amount empty',
  '结束金额必须大于 0 且最多 6 位小数': 'End amount must be greater than 0 with at most 6 decimals',
  结束金额必须大于起始金额: 'End amount must be greater than the from amount',
  '上一档缺少结束金额，无法衔接':
    'The previous tier has no end amount, so tiers cannot be contiguous',
  '阶梯必须连续且不重叠（起始金额应等于上一档结束金额）':
    'Tiers must be contiguous and non-overlapping (the from amount must equal the previous tier end amount)',
  '阶梯费率必须大于 0 且不超过 100': 'Tier rate must be greater than 0 and at most 100',
  仅阶梯规则可以填写阶梯: 'Only tiered rules may define tiers',
  '百分比费率必须大于 0 且不超过 100（最多 6 位小数）':
    'Percentage rate must be greater than 0 and at most 100 (max 6 decimals)',
  '固定金额必须大于 0（最多 6 位小数）': 'Fixed amount must be greater than 0 (max 6 decimals)',
  '固定金额不能超过 999.999999': 'Fixed amount cannot exceed 999.999999',
  // campaigns
  'Tags 最多 20 个': 'At most 20 tags',
  '请选择 Offer': 'Select an Offer',
  'Code 需匹配 ^[a-z0-9][a-z0-9_-]*$（≤60）': 'Code must match ^[a-z0-9][a-z0-9_-]*$ (≤60)',
  '语言需为 BCP-47 代码（如 en、zh-CN）': 'Language must be a BCP-47 code (e.g. en, zh-CN)',
  'Target Type 不是 NONE 时 Target Value 必填':
    'Target Value is required unless Target Type is NONE',
  'Target Type 为 NONE 时 Target Value 必须留空':
    'Target Value must be empty when Target Type is NONE',
  结束日期不能早于开始日期: 'End date cannot be earlier than the start date',
  '请输入 Destination URL': 'Enter a Destination URL',
  'Destination URL 最多 2048 个字符': 'Destination URL can be at most 2048 characters',
  'Destination URL 必须为 http(s) 链接': 'Destination URL must be an http(s) URL',
  'Destination URL 不得包含 subid/sub2id/gclid/irclickid（这些由 tracking template 追加）':
    'Destination URL must not contain subid/sub2id/gclid/irclickid (added by the tracking template)',
  'Destination URL 不是合法 URL': 'Destination URL is not a valid URL',
  请选择流量源: 'Select a traffic source',
  '请输入外部账号 ID': 'Enter the external account ID',
  '币种需为 ISO-4217（3 位字母）': 'Currency must be ISO-4217 (3 letters)',
  '请输入时区（IANA）': 'Enter the time zone (IANA)',
  'Google Ads customer id 需为 4–33 位数字（可含横杠，提交时去横杠）':
    'Google Ads customer ID must be 4–33 digits (dashes allowed, removed on submit)',
  '外部账号 ID 需为 4–64 位 A-Z a-z 0-9 _ -':
    'External account ID must be 4–64 characters of A-Z a-z 0-9 _ -',
  '时区需为合法的 IANA 时区（如 Asia/Shanghai、America/New_York）':
    'Time zone must be a valid IANA zone (e.g. Asia/Shanghai, America/New_York)',
  'Country 需为 ISO 3166-1 alpha-2（2 位字母）': 'Country must be ISO 3166-1 alpha-2 (2 letters)',
};

/** 字段标签（中文→英文，用于 requiredText/optionalText 模板消息）。 */
const LABELS: Record<string, string> = {
  账号名称: 'Account name',
  '外部账号 ID': 'External account ID',
  'Program 名称': 'Program name',
  '外部 Program ID': 'External Program ID',
  广告主名称: 'Advertiser name',
  'Offer 名称': 'Offer name',
  '外部 Offer ID': 'External Offer ID',
  描述: 'Description',
  分类: 'Category',
  'Campaign 名称': 'Campaign name',
  'Ad Group 名称': 'Ad Group name',
  语言: 'Language',
  'Placement 名称': 'Placement name',
  '外部 Placement ID': 'External Placement ID',
  结束金额: 'End amount',
  费率: 'Rate',
  开始日期: 'Start date',
  结束日期: 'End date',
  预算币种: 'Budget currency',
};

const ENTER_LABELS: Record<string, string> = {
  邮箱: 'your email',
  密码: 'your password',
  工作区名称: 'a workspace name',
  账号名称: 'the account name',
  '外部账号 ID': 'the external account ID',
  'Program 名称': 'the Program name',
  'Offer 名称': 'the Offer name',
  'Campaign 名称': 'the Campaign name',
  'Placement 名称': 'the Placement name',
  广告主名称: 'the advertiser name',
  平台: 'a network',
  平台账号: 'a network account',
  Program: 'a Program',
  起始金额: 'the from amount',
  费率: 'a rate',
};

export function translateValidationMessage(message: string): string {
  if (getCurrentLocale() === 'zh-CN') return message;
  if (EXACT[message]) return EXACT[message];
  let m = /^请输入(.+)$/.exec(message);
  if (m) return `Enter ${ENTER_LABELS[m[1].trim()] ?? m[1].trim()}`;
  m = /^(.+) 最多 (\d+) 个字符$/.exec(message);
  if (m) return `${LABELS[m[1].trim()] ?? m[1].trim()} can be at most ${m[2]} characters`;
  m = /^(.+) 必须为 http\(s\) 链接$/.exec(message);
  if (m) return `${LABELS[m[1].trim()] ?? m[1].trim()} must be an http(s) URL`;
  m = /^(.+) 需为非负数、最多 6 位小数且小于 1e12$/.exec(message);
  if (m)
    return `${LABELS[m[1].trim()] ?? m[1].trim()} must be a non-negative number with at most 6 decimals and below 1e12`;
  m = /^(.+) 需为 yyyy-MM-dd$/.exec(message);
  if (m) return `${LABELS[m[1].trim()] ?? m[1].trim()} must be yyyy-MM-dd`;
  m = /^(.+) 需为 ISO-4217（3 位字母）$/.exec(message);
  if (m) return `${LABELS[m[1].trim()] ?? m[1].trim()} must be ISO-4217 (3 letters)`;
  m = /^Tag "(.+)" 无效（需匹配 \^\[a-z0-9_-\]\{1,40\}\$$/.exec(message);
  if (m) return `Tag "${m[1].trim()}" is invalid (must match ^[a-z0-9_-]{1,40}$)`;
  m = /^(.+) 仅允许 A-Z a-z 0-9 \. _ ~ -（≤200）$/.exec(message);
  if (m) return `${LABELS[m[1].trim()] ?? m[1].trim()} allows only A-Z a-z 0-9 . _ ~ - (≤200)`;
  // 无法匹配：原样（不显示 key；避免丢信息）
  return message;
}
