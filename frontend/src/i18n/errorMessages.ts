/**
 * 错误码 → 中文文案（集中维护；设计 §7.1 / §7.5）。
 * 未知 code 用 ProblemDetail.detail 兜底，再退到按 HTTP 状态的通用文案。
 */
export const errorMessages: Record<string, string> = {
  UNAUTHENTICATED: '登录状态已失效，请重新登录',
  INVALID_CREDENTIALS: '邮箱或密码错误',
  INVALID_REFRESH_TOKEN: '登录状态已失效，请重新登录',
  WORKSPACE_ACCESS_DENIED: '你没有访问该资源或执行该操作的权限',
  VALIDATION_FAILED: '输入内容有误，请检查后重试',
  DATA_CONFLICT: '数据已变更或冲突，请刷新后重试',
  RATE_LIMITED: '操作过于频繁，请稍后重试',
  RATE_LIMIT_SERVICE_UNAVAILABLE: '服务暂不可用，请稍后重试',
  INTERNAL_SERVER_ERROR: '服务器内部错误，请稍后重试',
  LAST_OWNER_PROTECTION: '至少保留一名 OWNER',
  MEMBER_ROLES_REQUIRED: '成员至少需要一个角色',
  INVITATION_NOT_AVAILABLE: '邀请已不可用',
  INVITATION_ALREADY_PENDING: '该邮箱已有待处理的邀请',
  INVITATION_NOT_PENDING: '邀请不处于待处理状态',
  INVALID_WORKSPACE_INVITATION: '邀请链接无效或已过期',
  INVALID_MEMBERSHIP_STATE: '成员状态已变更，请刷新后重试',
  INVALID_CAMPAIGN_STATE: 'Campaign 状态已变更，请刷新后重试',
  INVALID_AD_GROUP_STATE: '广告组状态已变更，请刷新后重试',
  INVALID_TRACKING_LINK_STATE: '追踪链接状态已变更，请刷新后重试',
  INVALID_PLACEMENT_STATE: 'Placement 状态已变更，请刷新后重试',
  INVALID_LAUNCH_TASK_STATE: '任务状态已变更，请刷新后重试',
  INVALID_TRAFFIC_SOURCE_ACCOUNT_STATE: '流量源账号状态已变更，请刷新后重试',
  // 4.3 Affiliate（F2）
  AFFILIATE_NETWORK_NOT_FOUND: '平台不存在或已不可用',
  NETWORK_ACCOUNT_NOT_FOUND: '平台账号不存在或已无权访问',
  PROGRAM_NOT_FOUND: 'Program 不存在或已无权访问',
  OFFER_NOT_FOUND: 'Offer 不存在或已无权访问',
  COMMISSION_RULE_NOT_FOUND: '佣金规则不存在或已无权访问',
  INVALID_AFFILIATE_STATE: '资源当前状态不允许该操作，请刷新后重试',
  COMMISSION_RULE_OVERLAP: '佣金规则的生效期间与现有 ACTIVE 规则重叠',
  // 4.4 Campaign（F3）——状态类错误码（INVALID_CAMPAIGN_STATE 等）见上方 4.1–4.4 通用段
  CAMPAIGN_NOT_FOUND: 'Campaign 不存在或已无权访问',
  AD_GROUP_NOT_FOUND: '广告组不存在或已无权访问',
  LAUNCH_TASK_NOT_FOUND: 'Launch Task 不存在或已无权访问',
  TRACKING_LINK_NOT_FOUND: '追踪链接不存在或已无权访问',
  PLACEMENT_NOT_FOUND: 'Placement 不存在或已无权访问',
  TRAFFIC_SOURCE_ACCOUNT_NOT_FOUND: '流量源账号不存在或已无权访问',
  TRAFFIC_SOURCE_NOT_FOUND: '流量源不存在或已不可用',
  CAMPAIGN_MAPPING_CONFLICT: '该外部实体已映射到其他 Campaign',
  LAUNCH_PAYLOAD_INCOMPLETE: 'Launch payload 不完整，无法创建任务',
};

export const genericStatusMessages: Record<number, string> = {
  400: '请求有误，请检查后重试',
  401: '登录状态已失效，请重新登录',
  403: '没有权限执行该操作',
  404: '资源不存在或无权访问',
  409: '操作与当前状态冲突，请刷新后重试',
  413: '提交内容过大',
  429: '操作过于频繁，请稍后重试',
  500: '服务器内部错误，请稍后重试',
  503: '服务暂不可用，请稍后重试',
};
