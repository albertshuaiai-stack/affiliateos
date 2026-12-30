/// <reference types="vite/client" />

/**
 * 公开环境变量（仅非敏感配置；见 .env.example / 设计 §9.1）。
 * 禁止新增任何密钥 / token 类变量（VITE_* 会打进构建产物）。
 */
interface ImportMetaEnv {
  readonly VITE_API_BASE?: string;
  readonly VITE_APP_NAME?: string;
  readonly VITE_FEATURE_TRACKING?: string;
  readonly VITE_FEATURE_ANALYTICS?: string;
  readonly VITE_FEATURE_COMMISSION?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
