export interface FeatureFlags {
  tracking: boolean;
  analytics: boolean;
  commission: boolean;
}

export interface AppEnv {
  /** API 基路径（同源），默认 /api/v1 */
  apiBase: string;
  /** 应用显示名 */
  appName: string;
  /** 模块就绪开关（占位模块；后端接口就绪后再打开） */
  featureFlags: FeatureFlags;
}

/** 仅读取公开的 VITE_* 变量；与 ImportMetaEnv 兼容，便于单测注入。 */
export interface EnvSource {
  readonly VITE_API_BASE?: string;
  readonly VITE_APP_NAME?: string;
  readonly VITE_FEATURE_TRACKING?: string;
  readonly VITE_FEATURE_ANALYTICS?: string;
  readonly VITE_FEATURE_COMMISSION?: string;
}

function readFlag(value: string | undefined): boolean {
  return value === 'true' || value === '1';
}

function trimTrailingSlash(value: string): string {
  return value.replace(/\/+$/, '');
}

export function readEnv(source: EnvSource = import.meta.env): AppEnv {
  const apiBase = (source.VITE_API_BASE ?? '').trim();
  const appName = (source.VITE_APP_NAME ?? '').trim();
  return {
    apiBase: trimTrailingSlash(apiBase) || '/api/v1',
    appName: appName || 'AffiliateOS',
    featureFlags: {
      tracking: readFlag(source.VITE_FEATURE_TRACKING),
      analytics: readFlag(source.VITE_FEATURE_ANALYTICS),
      commission: readFlag(source.VITE_FEATURE_COMMISSION),
    },
  };
}

export const env: AppEnv = readEnv();
