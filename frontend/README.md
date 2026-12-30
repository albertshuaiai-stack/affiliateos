# AffiliateOS Web Console — `frontend/`

AffiliateOS 内部运营控制台（Web Console）前端。技术栈按 ADR-009（Accepted）固定为
**React 19 + TypeScript + Vite SPA**，与后端同仓库、独立构建（`npm run build` → `dist/` 静态文件，
由 Nginx 同源托管 + `/api` 反代），运行时不依赖 Node。

> 当前状态：**F0 前端基础设施**（工程初始化 / API client 基础 / 路由骨架 / 测试基础 / Playwright 冒烟；
> F0 验收：typecheck / lint / 33 条单测 / build / 3 条 E2E 冒烟均通过，见 README 末尾「F0 已落地」）。
> 登录、会话状态机、权限门控与业务页面在 F1–F5 分阶段接入；设计见
> `docs/design/2026-12-30_16_前端_WebConsole_设计_v1.md`（v1.1，文档在工作区 `docs/`，不在本仓库）。

## 环境要求

- Node.js **22 LTS**（`.nvmrc` = `22`；`engines` >= 20.19.0），npm 10+；
- 无需 sudo；不引入任何外部 CDN / 第三方脚本（CSP 自足）。

## 快速开始

```bash
cd frontend
npm ci                 # 首次或依赖变更后；本目录提交 package-lock.json
cp .env.example .env.local   # 可选：本地自定义（.env.local 不入库）
npm run dev            # http://localhost:5173；/api 代理到 http://127.0.0.1:8080
```

| 脚本                              | 说明                                                                  |
| --------------------------------- | --------------------------------------------------------------------- |
| `npm run dev`                     | Vite 开发服务器（`/api` 反代本机后端，不引入 CORS）                   |
| `npm run build`                   | `tsc -b`（严格类型检查）+ `vite build` → `dist/`                      |
| `npm run preview`                 | 预览构建产物（端口 4173）                                             |
| `npm run test`                    | Vitest + Testing Library 单测（`src/**/*.test.{ts,tsx}`）             |
| `npm run test:e2e`                | `npm run build` + Playwright 冒烟（`e2e/`，只验证静态产物，不连后端） |
| `npm run lint`                    | ESLint 9 flat config（TS + react-hooks + react-refresh）              |
| `npm run typecheck`               | 仅类型检查（`tsc -b`）                                                |
| `npm run format` / `format:check` | Prettier                                                              |

### E2E 浏览器依赖

Playwright 需要 Linux 版 Chromium（Chrome for Testing + headless shell）：

```bash
npx playwright install chromium            # 下载到 ~/.cache/ms-playwright
# 官方 CDN 慢/受限时用镜像（2026-12-30 在 WSL 实测 27s 装完，约 208MB + 132MB）：
PLAYWRIGHT_DOWNLOAD_HOST=https://cdn.npmmirror.com/binaries/playwright npx playwright install chromium
# 若提示缺少系统库，需要管理员安装（WSL 里 sudo 由用户/运维执行，开发脚本不使用 sudo）：
#   npx playwright install-deps chromium
```

2026-12-30 在 WSL（Ubuntu-24.04）已用镜像装好 Chromium Headless Shell 161.0.8219.4，未执行
`install-deps`（现有系统库够用），`npm run test:e2e` **3 条冒烟全通过**。未装浏览器时
`npm run test:e2e` 会报 `Executable doesn't exist`，按上面安装后即可运行。

## 环境变量

构建时注入、**仅公开值**（`VITE_*` 会打进产物，**禁止**放任何密钥 / token / 私钥）：

| 变量                      | 默认          | 说明                                         |
| ------------------------- | ------------- | -------------------------------------------- |
| `VITE_API_BASE`           | `/api/v1`     | API 基路径（同源；生产由 Nginx 反代 `/api`） |
| `VITE_APP_NAME`           | `AffiliateOS` | 应用显示名（顶栏/标题）                      |
| `VITE_FEATURE_TRACKING`   | `false`       | 4.6 Tracking 模块就绪开关（接口就绪后再开）  |
| `VITE_FEATURE_ANALYTICS`  | `false`       | 4.10 Analytics 模块就绪开关                  |
| `VITE_FEATURE_COMMISSION` | `false`       | 4.7 Commission 模块就绪开关                  |

读取入口：`src/lib/env.ts`（`env`）；类型声明：`src/vite-env.d.ts`。
本地开发代理目标在 `vite.config.ts`（`server.proxy['/api']` → `http://127.0.0.1:8080`）。

## 目录结构

```
frontend/
├─ e2e/                     # Playwright E2E（F0 冒烟；mock 仅测试环境）
├─ public/                  # 静态资源（favicon）
├─ src/
│  ├─ api/
│  │  ├─ client.ts          # fetch 封装：base /api/v1、Bearer、ProblemDetail+code、401 单次 refresh+重放
│  │  ├─ problem.ts         # ApiError / ProblemDetail 解析 / 错误文案映射入口
│  │  ├─ session.ts         # 会话骨架：access 内存 + refresh localStorage 共享 + Web Locks + BroadcastChannel
│  │  └─ adapters.ts        # 分页适配器（Page<T> 统一视图模型）
│  ├─ app/                  # QueryClient 默认值 / Providers / 路由表（createBrowserRouter）
│  ├─ components/
│  │  ├─ ui/                # shadcn/ui 组件（button / card / input / label；源码在本仓库可改）
│  │  └─ layout/AppShell.tsx# 顶栏 + 左侧导航 + 内容区骨架（F1 接入权限/切换器）
│  ├─ pages/                # F0 占位页：Login / 403 / 404 / 工作区首页占位
│  ├─ i18n/errorMessages.ts # 错误码 → 中文文案（集中维护；中文优先，预留 i18n 结构）
│  ├─ lib/                  # env / queryKeys / cn 工具
│  └─ test/setup.ts         # Vitest 环境（jest-dom + RTL cleanup）
├─ components.json          # shadcn/ui 配置（新增组件用 `npx shadcn@latest add ...`）
├─ vite.config.ts           # React + Tailwind v4 插件、@ 别名、dev 代理、Vitest 配置
├─ playwright.config.ts     # E2E 配置（webServer = vite preview）
└─ .env.example
```

## F0 已落地 / 未落地

已落地：

- Vite + React 19 + TS 严格模式；React Router v7（library/data 模式）；TanStack Query v5；react-hook-form + zod；Tailwind CSS v4 + shadcn/ui 最少组件；Vitest + Testing Library；Playwright 配置 + 3 条冒烟；ESLint + Prettier。
- API client 基础：同源 `/api/v1`、Bearer、ProblemDetail + `code` → `ApiError`（中文文案集中映射）、401 单次 refresh + 单次重放、403 不刷新、写请求不自动重试、网络错误归一。
- 会话骨架（设计 v1.1 §3.4 的核心部分）：access 仅内存；refresh 写 `localStorage["ao.refresh"]`（不可用时降级 sessionStorage）；同标签页单飞；跨标签页 Web Locks（`ao-refresh-lock`，不支持时 localStorage 租约锁）+ BroadcastChannel（`ao-auth`，消息 `auth:access` / `auth:logout` / `auth:who-has-token` / `auth:refresh-failed`）；持锁后重读 refresh，已被其它标签页轮换时不重复调用 `/auth/refresh`；刷新失败清会话并广播。
- Query 默认值：查询重试 1 次、窗口聚焦不自动刷新、写请求不自动重试（内存缓存，不持久化）。
- 路由骨架：`/login`（占位）、`/forbidden`（403）、`*`（404）、`/w/:ws`（AppShell 占位）。

留给 F1（等 G1 接口 + lead 指令）：

- 登录/注册/邮箱验证/邀请接受/工作区选择；`POST /auth/logout` 与登出广播流程；会话恢复后的路由守卫与 `next` 回跳。
- `initSessionSync()` 已接入 `main.tsx`；`restoreSession()` 尚未在启动时调用（F1）。
- G1 `GET /api/v1/workspaces/{ws}/me` 权限上下文、`useCan`、按权限渲染导航；切 ws 时 `['ws', id]` 缓存隔离。
- 降级到 sessionStorage 时的顶部告警条；Refresh 状态机的完整错误/重试路径与测试。
- MSW 契约测试（F1 起按后端真实 JSON 样本做 fixture）。

## 安全约定（必须遵守）

- access token 只存内存（`session.ts`），**不写** localStorage / sessionStorage / URL / 日志；
- refresh token 只按设计 v1.1 §3.4 存 `localStorage["ao.refresh"]`（sessionStorage 仅降级），
  不进入任何日志、错误消息、URL；广播只走同源 BroadcastChannel；
- `VITE_*` 只放公开配置；任何密钥 / token / 私钥一律不得进入前端代码或构建产物；
- 401 → 最多一次 refresh + 一次重放；403 不触发 refresh；refresh 请求自身不重试；
- 测试 mock / 测试后门**仅测试环境**（F1 起）；生产构建不包含任何 mock 或回执模拟；
- 不引入第三方 CDN、外部字体、统计脚本（CSP：`default-src 'self'`，由 Nginx 下发）。

## 约定

- 路径别名 `@/` → `src/`；import 顺序：外部包 → `@/` 绝对别名 → 相对路径。
- 所有 workspace 作用域 query key 必须以 `['ws', workspaceId, ...]` 开头（`src/lib/queryKeys.ts`）。
- 新增 shadcn/ui 组件用 CLI 或按源码提交到 `src/components/ui/`（不要引远程 CDN）。
- 提交：conventional commit；只提交 `frontend/` 内文件；`package-lock.json` 必须入库。
