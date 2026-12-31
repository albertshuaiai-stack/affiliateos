import { getCurrentLocale, type Locale } from '@/i18n';
import {
  errorMessages,
  errorMessagesEn,
  genericStatusMessages,
  genericStatusMessagesEn,
} from '@/i18n/errorMessages';

/** 后端 400 字段级错误（新 API 为 errors: [{field, code}]，旧 API 可能没有） */
export interface ApiFieldError {
  field?: string;
  code?: string;
  message?: string;
}

/** RFC 7807 ProblemDetail + 顶层 code（无 instance） */
export interface ProblemDetailBody {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
  errors?: ApiFieldError[];
  [key: string]: unknown;
}

export const NETWORK_ERROR_CODE = 'NETWORK_ERROR';

export interface ApiErrorInit {
  status: number;
  code: string;
  message: string;
  detail?: string;
  fields?: ApiFieldError[];
  body?: unknown;
}

/** 统一的 API 错误：HTTP 状态 + 稳定 code + 可直接展示的中文 message。 */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail?: string;
  readonly fields: ApiFieldError[];
  readonly body?: unknown;

  constructor(init: ApiErrorInit) {
    super(init.message);
    this.name = 'ApiError';
    this.status = init.status;
    this.code = init.code;
    this.detail = init.detail;
    this.fields = init.fields ?? [];
    this.body = init.body;
  }
}

export function isApiError(value: unknown): value is ApiError {
  return value instanceof ApiError;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** 把未知响应体识别为 ProblemDetail（至少带 title/detail/code 之一）。 */
export function toProblemDetail(body: unknown): ProblemDetailBody | null {
  if (!isRecord(body)) return null;
  const hasKnownField =
    typeof body.code === 'string' ||
    typeof body.detail === 'string' ||
    typeof body.title === 'string';
  if (!hasKnownField) return null;
  return body as unknown as ProblemDetailBody;
}

/**
 * code → 当前语言文案（i18n v1.4；error code 为 key；不翻译后端 detail 正文）。
 * 中文（历史兼容）：已知 code → ProblemDetail.detail（仅 4xx 且像样）→ 通用文案；
 * 英文：已知 code → 按 HTTP 状态通用文案（**不用后端中文 detail**）→ 兜底。
 */
export function problemMessage(
  code: string | undefined,
  status: number,
  detail?: string,
  locale: Locale = getCurrentLocale(),
): string {
  const isZh = locale === 'zh-CN';
  const byCode = isZh ? errorMessages : errorMessagesEn;
  if (code && byCode[code]) return byCode[code];
  const fallbackDetail = typeof detail === 'string' ? detail.trim() : '';
  const detailIsSafe =
    fallbackDetail.length > 0 &&
    fallbackDetail.length <= 300 &&
    !/java\.|Exception|at\s+\w+\./.test(fallbackDetail);
  if (isZh && status >= 400 && status < 500 && detailIsSafe) return fallbackDetail;
  const generic = isZh ? genericStatusMessages : genericStatusMessagesEn;
  const byStatus = generic[status];
  if (byStatus) return byStatus;
  return isZh ? '请求失败，请稍后重试' : 'Request failed. Please try again later.';
}
