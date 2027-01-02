# AffiliateOS Web Console — `frontend/`

AffiliateOS 内部运营控制台（Web Console）前端。技术栈按 ADR-009（Accepted）固定为
**React 19 + TypeScript + Vite SPA**，与后端同仓库、独立构建（`npm run build` → `dist/` 静态文件，
由 Nginx 同源托管 + `/api` 反代），运行时不依赖 Node。

> 当前状态：**F4（4.6 Tracking：转化 / 归因 / 对账 / Webhook 令牌）进行中**；F1–F3 已合入 main（F3 = `816d0da`）；其后按 4.1/4.2 设置页与成员/邀请/审计 → F5（等 4.7/4.10）。
> F2 范围：平台目录、平台账号与凭证、Programs、Offers、佣金规则（含 tiers 表单）；剩余占位模块（Tracking/Commission/Analytics）见 F4/F5。
> P1 反馈组件与文案规范：见「P1 修复」段（语义色 token、统一 StatusBadge、EmptyState/Toast/ErrorState、内部语言清理）。
> 设计见 `docs/design/2026-12-30_16_前端_WebConsole_设计_v1.md`（v1.1，文档在工作区 `docs/`，不在本仓库）。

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

| 脚本                              | 说明                                                                                  |
| --------------------------------- | ------------------------------------------------------------------------------------- |
| `npm run dev`                     | Vite 开发服务器（`/api` 反代本机后端，不引入 CORS）                                   |
| `npm run build`                   | `tsc -b`（严格类型检查）+ `vite build` → `dist/`                                      |
| `npm run preview`                 | 预览构建产物（端口 4173）                                                             |
| `npm run test`                    | Vitest + Testing Library + MSW 契约测试（`src/**/*.test.{ts,tsx}`）                   |
| `npm run test:e2e`                | `npm run build` + Playwright E2E（`e2e/`：冒烟 + 认证流程；测试内 `page.route` mock） |
| `npm run lint`                    | ESLint 9 flat config（TS + react-hooks + react-refresh）                              |
| `npm run typecheck`               | 仅类型检查（`tsc -b`）                                                                |
| `npm run format` / `format:check` | Prettier                                                                              |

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
`install-deps`（现有系统库够用）。未装浏览器时 `npm run test:e2e` 会报 `Executable doesn't exist`，
按上面安装后即可运行。

E2E 的 API 模拟只用 **Playwright `page.route`（测试进程内）**，不进入产品代码、不含生产 mock/后门；
`src/test/msw` 的 MSW 只在 Vitest 中由 `setup.ts` 启动（生产构建不打包）。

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

## 目录结构（F1）

```
frontend/
├─ e2e/
│  ├─ smoke.spec.ts          # 登录页 / 未登录跳转 / 403 / 404（不连后端）
│  └─ auth.spec.ts           # 登录→选择工作区→外壳→退出登录；邮箱验证；注册（page.route mock）
├─ public/                   # 静态资源（favicon）
├─ src/
│  ├─ api/
│  │  ├─ client.ts           # fetch 封装：base /api/v1、Bearer、ProblemDetail+code、401 单次 refresh+重放
│  │  ├─ session.ts          # 会话（§3.4 定稿）：access 内存 + refresh localStorage 共享 + Web Locks + BroadcastChannel + 租约锁降级
│  │  ├─ auth.ts             # 4.1 认证接口（login/register/verify-email/resend/me）
│  │  ├─ workspaces.ts       # GET/POST /workspaces、G1 GET /workspaces/{ws}/me
│  │  ├─ url.ts              # 站内相对路径 → 同源 URL（拒绝绝对地址）
│  │  ├─ problem.ts          # ApiError / ProblemDetail 解析 / 错误文案映射入口
│  │  └─ adapters.ts         # 分页适配器（Page<T> 统一视图模型）
│  ├─ app/
│  │  ├─ RootLayout.tsx      # 启动 restoreSession + 会话结束全局处理（清缓存/跳登录/过期提示标记）
│  │  ├─ guards.tsx          # RequireAuth / PublicOnly
│  │  ├─ HomeRedirect.tsx    # / → 最近 ws / 唯一 ws / choose-workspace
│  │  ├─ router.tsx          # 路由表（登录/注册/验证/选择 ws/工作区外壳/403/404）
│  │  ├─ useSession.ts       # useSyncExternalStore 订阅会话快照
│  │  ├─ query-client.ts     # 查询重试（仅网络/5xx）、写不重试、无自动轮询
│  │  └─ providers.tsx
│  ├─ features/
│  │  ├─ auth/               # schemas（zod）、LogoutButton、ResendVerificationForm、useAuthMe、session-expired 标记
│  │  └─ workspace/          # WorkspaceGate（G1）、workspace-context（useCan/usePermissions）、WorkspaceSwitcher、last-workspace
│  ├─ components/
│  │  ├─ ui/                 # shadcn/ui 组件（button / card / input / label；源码在本仓库可改）
│  │  ├─ feedback/           # LoadingState / ErrorState
│  │  ├─ RequirePermission.tsx
│  │  └─ layout/AppShell.tsx # 顶栏（切换器/用户/退出）+ 按权限渲染的导航 + 内容区
│  ├─ pages/                 # Login / Register / VerifyEmail / ChooseWorkspace / WorkspaceHome / Settings / 403 / 404 / 模块占位
│  ├─ i18n/errorMessages.ts  # 错误码 → 中文文案（集中维护；中文优先，预留 i18n 结构）
│  ├─ lib/                   # env / queryKeys / navigation（next 白名单）/ cn
│  └─ test/                  # setup（MSW 生命周期）、msw handlers+server、renderApp、resetAuthState
├─ components.json           # shadcn/ui 配置（新增组件用 `npx shadcn@latest add ...`）
├─ vite.config.ts            # React + Tailwind v4 插件、@ 别名、dev 代理、Vitest 配置（jsdom url 固定）
├─ playwright.config.ts      # E2E 配置（webServer = vite preview）
└─ .env.example
```

## F1 已落地

- **会话（设计 v1.1 §3.4 定稿）**：access 仅内存；refresh 存 `localStorage["ao.refresh"]`（同源共享；不可用时降级 sessionStorage）；
  标签页内单飞 + 跨标签页 Web Locks（`ao-refresh-lock`，不支持时 localStorage 租约锁 `ao.refresh.lock`）+
  BroadcastChannel（`ao-auth`：`auth:access` / `auth:logout` / `auth:who-has-token` / `auth:refresh-failed`）；
  持锁后重读 refresh，已被其它标签页轮换时不再调用 `/auth/refresh`（等其广播 access）；
  刷新失败 → 清 refresh/access + 写 `ao.session-end` 标记 + 广播 → 所有标签页回 `/login`（过期带 `next` + “会话已过期”提示）；
  冷启动/新标签页 `restoreSession()`（先借 access，再进锁刷新）；40x/403 不刷新、5xx 不自动重试写请求。
- **登录/注册/邮箱验证**：`POST /auth/login`（zod 校验 + `INVALID_CREDENTIALS` → “邮箱或密码错误” + `next` 白名单回跳）、
  `POST /auth/register`（202 通用响应 → “查收验证邮件” + 重发）、`POST /auth/verify-email`（自动 POST 一次、清掉 URL token、失败给重发入口）、
  `POST /auth/resend-verification`（202 / 429/503 文案）。
- **退出登录**：`POST /auth/logout`（在刷新锁内取当前 refresh，只由触发标签页调用一次，失败也继续）→ 清 refresh/access → 广播 logout →
  所有标签页回 `/login`；同时 `queryClient.clear()`（不跨用户残留）。
- **路由守卫**：匿名访问受保护页面 → `/login?next=<站内相对路径>`（`next` 拒绝外部地址/`//`/反斜杠/控制字符/认证页回环）；
  已登录访问 `/login`、`/register` → 回 `/`；`/` → 最近工作区（sessionStorage `ao.last-ws`）→ 唯一工作区自动进入 → `/choose-workspace`；
  404 / 403 页面；`/forbidden` 直达。
- **工作区**：`/choose-workspace`（列表 + 创建 `POST /workspaces` 201 → 进入新 ws）；AppShell 工作区切换器（保留当前模块路径、
  `cancelQueries` + `removeQueries(['ws', prev])` 清旧 ws 缓存、新 ws 重新拉 G1）；`GET /workspaces` 缓存非 ws 作用域。
- **G1 权限上下文（接口适配器）**：`WorkspaceGate` 调 `GET /api/v1/workspaces/{ws}/me` → `{workspaceId, membershipStatus, roleCodes[],
permissions[]}`；`useCan(permission)` / `usePermissions()` 只读 `permissions[]`（**不做角色→权限映射**）；导航按权限码过滤；
  无权限路由 → 403（`RequirePermission`）；403/404 → 403 页面；其它错误 → 错误态 + 重试；G1 加载中不渲染模块。
  后端是否已提供该接口以实际为准（小合）；未就绪时工作区页会显示 403/错误态（**不提供生产 mock/降级映射**）。
- **外壳/状态**：顶栏（工作区切换器、用户邮箱、退出登录）+ 左侧导航（首页 / Affiliate / Campaigns / Tracking / Commission / Analytics / 设置，
  按权限渲染）+ 内容区；403/404/加载/错误态；sessionStorage 降级时显示“多标签页会话未启用”告警条；
  个人资料只读 + 当前工作区权限码展示（设置页）。
- **占位模块**：`/w/:ws/{campaigns,tracking,commission,analytics}` 为占位页（F3–F5 替换），分别按
  `campaigns:read` / `tracking:read` / `commission:read` / `analytics:read` 门控。
- **测试**：Vitest 13 files / 71 tests（含 MSW 契约测试：登录/注册/验证/重发/工作区/切换/过期/登出/权限 403）；
  Playwright E2E **6 passed**（smoke 3 + auth 3，`page.route` 测试内 mock；2026-12-30 WSL 实测 3.1s）。

## F2 已落地（4.3 Affiliate 主数据）

- **路由**（全部 `RequirePermission(affiliate:read)` + `AffiliateLayout` 子导航）：
  `/w/:ws/affiliate` → `networks`（平台目录）、`accounts`、`accounts/:accountId`、`programs`、`programs/:programId`、
  `offers`、`offers/:offerId`（概览 Tab；`/commission-rules` 佣金规则 Tab）、`commission-rules/:ruleId`。
- **平台目录**：只读表（code / name / websiteUrl / defaultCurrency / status；`GET /affiliate-networks?status=`，数组）；空态/错误态。
- **平台账号**：分页（page/size 入 URL、20/50/100）+ 平台/状态筛选 + 清除筛选；列表列：名称、平台、外部账号 ID、状态、[凭证]、同步、更新时间、操作；
  `affiliate:manage` 可「新建账号」（平台仅 ACTIVE、label≤120、externalAccountId≤255）→ 201 → 列表刷新。
  详情：基本信息 + 编辑（label / externalAccountId / status ACTIVE⇄DISABLED）+ 凭证卡片（**仅 `affiliate:credentials_manage` / OWNER 可见/可写**）：
  只显示「已配置/未配置」（绝不回显明文/密文）；写-only 表单为动态 key/value（value 为 password 输入、`autoComplete=off`，提交后立即清空）→
  `PUT /network-accounts/{id}/credentials` → 版本/状态提示；删除需确认对话框 → `DELETE .../credentials`。
- **Programs**：分页 + 平台账号/状态筛选 + 「包含已归档」（仅 manage；`includeArchived=true`，非 manage 后端 403 故不展示）；
  新建（平台账号必须 ACTIVE；name≤200、externalProgramId≤255、advertiserName≤200、programUrl http(s)≤2048）；详情编辑 + 归档（确认对话框；状态机 ACTIVE→PAUSED/ENDED/ARCHIVED 等；ARCHIVED 终态）。
- **Offers**：分页 + Program/状态筛选 + 包含已归档（manage）；列表列：名称、Program、外部 Offer ID、国家、币种、状态、更新时间；
  新建（Program 非归档、name≤200、landingUrl/trackingUrl http(s)≤2048 且不得含 gclid/clickid，tracking 不得含 subid/sub2id；termsUrl 可选；
  countries ISO-2 逗号分隔 ≤50 自动大写去重；currency ISO-4217）；详情概览 Tab 编辑 + 归档（确认；已归档不能用于新 Campaign）。
- **佣金规则**：Offer Tab 下分页列表（类型/费率/币种/生效期/状态/版本/更新时间；含归档仅 manage）；新建/编辑共用 `RuleForm`：
  PERCENTAGE 0<rate≤100、FIXED_AMOUNT 0<rate≤999.999999、TIERED_PERCENTAGE 不带 rate 且 1–20 档（连续不重叠、仅最后一档可空 toAmount、
  档位费率 (0,100]、tierOrder 自动 0..n）；归档走 `POST /commission-rules/{id}/archive`（确认对话框；已归档 409 → 文案）；
  `409 COMMISSION_RULE_OVERLAP` / `403` / `400` 显示 `code` 映射文案。规则详情页可编辑 + 归档。
- **通用组件**：`Badge`/`StatusBadge`、`Table*`、`Select`、`Textarea`、`ConfirmDialog`（danger 确认/ESC/失败保留并显示错误）、`Pagination`、
  `MissingResource`（403/404 统一卡片）、`CardGrid`；`useUrlQuery`/`readPageParams`（筛选/分页入 URL）；`formatDateTime`（本地时区，不做金额运算）。
- **测试**：新增 F2 契约测试（MSW 内存 store，形状对齐后端 DTO；创建/编辑/归档/凭证写删可回读）：
  平台目录筛选、账号列表/创建/只读/ADMIN 无凭证列、凭证写-only + 删除确认、Programs 列表/新建/校验/编辑/归档/只读、
  Offers 列表/校验/创建/编辑/归档/只读、佣金规则列表/阶梯新建/校验/归档/详情编辑/只读、schema 与载荷单测。
- **权限**：读 `affiliate:read`；写 `affiliate:manage`；凭证 `affiliate:credentials_manage`（仅 OWNER）——全部来自 G1 `permissions[]`
  （`useCan`）；**不维护角色→权限映射**。非 manage 不渲染写按钮/表单并给出只读说明。

## P1 修复（T-2026-12-30-11：小舍走查 P1 三条）

- **语义色 token（P1-1）**：`index.css` `@theme inline` 补 `--color-success/warning/info`（含 `-soft` / `-foreground`）与 `:root` 值；
  全站 `bg-success/10`、`border-warning/40` 等 18 处 class 生效；`badge.tsx` 改用 token（无硬编码 hex）。
- **内部语言清理（P1-2）**：界面不再出现规格编号（F1/G1/4.4/G10）、权限码、原始错误码、状态英文原值；
  权限只读提示统一为「只读：你没有修改权限…」，错误码/技术字段只进 `title` / ErrorState 折叠「技术详情」；
  **统一 `StatusBadge`**（`src/components/StatusBadge.tsx` + `src/lib/statusLabels.ts`）：徽标正文只显示中文（原值放 `title`），
  F2/F3 复用同一实现（`features/*/StatusBadge.tsx` 改为 re-export）。角色名（OWNER 等）与业务字段名保留。
- **共享反馈组件（P1-3）**：
  - `components/feedback/EmptyState.tsx`：图标 + 一句话 + 主操作（CTA 由调用方按 `useCan` 传入，MEMBER 不渲染）；F2/F3 列表与映射/流量源空态已接入。
  - `components/feedback/Toast.tsx`：`ToastProvider`（`AppProviders` 顶层）+ `useToast()`（success/error，6s 自动消失、相同消息去重）；
    写操作成功/归档等反馈统一走 toast（F2 详情页/规则表单 + F3 各页；表单字段错误、对话框内错误仍内联）。
  - `components/feedback/ErrorState.tsx`：新增 `code`（折叠到「技术详情」，主文案不暴露内部码）。
- **E2E（affiliate 流程，P2-1）**：新增 `e2e/affiliate.spec.ts`（Playwright `page.route` mock；登录 → 平台目录 → 平台账号创建 →
  详情写凭证（写-only：保存后清空、不回显、已配置）→ 刷新后仍已配置（refresh 恢复）→ 删除凭证确认 → 未配置）。E2E 共 7 条。
- 说明：F2/F3 的 `FieldError` 尚未统一挂 `aria-describedby`、弹窗焦点陷阱与 SecretRevealDialog 基础组件为 F3 走查后续项（见下）。

## F3 已落地（4.4 Campaign 页面 + 首跑清单）

- **路由（设计 §4.2）**：`/w/:ws/campaigns`（列表）、`/w/:ws/campaigns/new`（独立新建页，需 `campaigns:manage`）、
  `/w/:ws/campaigns/:id?tab=`（Tab 入 URL：`ad-groups` / `launch-tasks` / `tracking-links` / `placements` / `mappings`，无 tab = 概览）；
  旧路径型 Tab（`/campaigns/:id/ad-groups` 等）仅作兼容重定向；`/w/:ws/dashboard` 与 `/w/:ws` 同页（首跑清单）。
  设置：`/w/:ws/settings/integrations`（`#traffic-sources`、`#traffic-source-accounts`）；旧 `/settings/traffic-sources`、`/settings/traffic-source-accounts` 重定向到锚点。
- **Campaign 列表**：分页/筛选（Offer/状态/Country/Tag/Google Ads Customer ID/包含已归档〔仅 manage〕）入 URL；筛选表单「应用筛选/清除筛选」；
  行内 Offer 链接、预算/目标/标签展示；空态 CTA（仅 manage）。
- **Campaign 新建独立页**：Offer（仅非归档，选中后展示并限制国家）、name/code/description/country/language/dailyBudget+budgetCurrency/
  targetType+targetValue（NONE 时只读留空）/startDate/endDate/tags（≤20、小写去重）/adGroupName/trafficSourceCode；zod 镜像后端校验；
  成功后进详情并提示「已自动关联 Offer、创建默认 Ad Group 与标签」。
- **Campaign 详情**：头部（状态徽标中文、Offer 链接、流量源、国家、预算、目标、时间、标签）+ 状态动作（暂停/恢复/完成/归档；确认对话框；
  无直接启用按钮；409 状态变更 → 刷新详情+提示；归档/完成说明「仅内部登记状态，不改 Google Ads 侧；归档保留历史归因」）。
  - 概览：只读信息网格 + 编辑（PUT 部分更新；tags 整包替换；无变更禁用保存；COMPLETED/ARCHIVED 不可编辑并说明）。
  - 广告组：列表/新建/行内改名与状态（ACTIVE↔PAUSED→ARCHIVED；草稿只能随 Launch 激活；重名提示；归档终态）。
  - 投放任务（Launch Tasks）：列表（状态/动作/账号/attempt/lease/错误/时间；详情展开 payload/digest/审批未启用）+ 创建（仅草稿 Campaign + manage +
    ACTIVE Google Ads 流量源账号；无账号引导 → 设置 › 集成与流量源；重复内容 409 → 提示已在执行/排队；不提供回调/回执模拟；手动刷新）。
  - 追踪链接：列表（短码/短链路径/状态/目标地址/finalUrl/UTM）+ 创建（目标地址规则/UTM/版位/流量源；host 需属 Offer 的落地/追踪域名；
    创建成功展示 shortPath + 短链 URL + finalUrl + 复制 + 打开短链）+ 行内编辑 + 禁用/启用/归档确认（仅启用中可跳转）。
  - 版位（Placements）：列表/新建/行内编辑改名/外部ID/国家/状态/归档确认。
  - 映射（Mappings）：只读（来自 Campaign 详情响应）；空态提示「投放任务成功后自动出现」。
- **设置 › 集成与流量源**（`/settings/integrations`）：流量源目录只读（8 条 code 升序）+ 流量源账号（创建/轮换 token/吊销；token 仅创建/轮换时
  一次性弹窗显示，不落存储；已吊销禁用轮换吊销；「广告推送开关」只读）；MEMBER 只见目录 + 「需管理权限」提示。
- **首跑清单 5 步进度卡**（首页/Dashboard，小产 v0.3）：账号凭证 → Offer → Campaign → 流量源+投放任务 → 等回传/数据（未就绪显示「稍后开放」待定）；
  只读现有接口判定（不新增 API/不写状态/不模拟回执）；过程进度条 + 当前步骤高亮 + 按钮按权限（MEMBER 只读「由管理员完成」）；
  接口失败该步「暂时无法检查」+ 重试；显示数据截至时间；判定纯函数 `features/dashboard/firstRun.ts` 有单测。
- **测试**：F3 新增 5 个测试文件（schemas/pages：列表+新建页、详情+广告组+映射+投放任务、追踪链接、版位、流量源账号/目录/设置入口）+ 首跑清单单测与页面测试；
  MSW 内存 store（`test/msw/campaign-handlers.ts`，角色 fixture：ws-1=OWNER 可写、ws-2=MEMBER 只读；offer 复用 4.3 fixture）。
  E2E：`e2e/affiliate.spec.ts`（P1 提交已加，7 条）；F3 未新增 E2E（首跑清单/投放任务 E2E 留待后续）。
- **术语**：Tab 用中文（广告组 / 投放任务（Launch Tasks）/ 追踪链接 / 版位 / 映射）；字段名与部分说明保留英文业务名（见「未落地/后续」）。
- **F3 走查 P1（commit `e415eb7`；小稽/小舍 4 项）**：Dialog 基础（`components/ui/dialog.tsx`：portal / 焦点陷阱 / 初始焦点 / 关闭恢复 / 滚动锁 / ESC+遮罩可配 / aria-modal+labelledby+describedby）；
  ConfirmDialog 基于 Dialog 并分级（`acknowledge` 高影响勾选「我已了解后果」默认不勾、确认按钮禁用；低影响 pause/resume 传 false；AdGroup 归档改走确认框；TSA 轮换/吊销 danger+acknowledge）；
  SecretRevealDialog（一次性 token 弹窗：仅「我已保存（关闭）」可关，ESC/遮罩不关闭；复制失败选中 + Ctrl+C 提示；不写存储/日志）；FieldError `id` + 输入 `aria-describedby`
  （Campaign 新建/概览/投放任务/广告组/追踪链接/版位/流量源账号；新建页 language / budgetCurrency / adGroupName 三字段无 aria-invalid 暂未接 describedby）；文案清理（确认说明去状态箭头/内部表名、
  选择占位、`已归档（不可恢复）`、`已吊销（不可再次操作）`、payload 包进「技术信息」折叠、设置/首页角色中文化、权限码列表移除、F2 残留英文状态机/OWNER 文案）。
- **仍未覆盖（后续 commit）**：上述 3 字段 describedby；骨架屏；未保存变更提醒；Pagination 跳页；axe；部分字段名/术语仍英文。

## F4 已落地（4.6 Tracking：转化 / 归因 / 对账 / Webhook 令牌）

- **路由**：`/w/:ws/tracking` → 重定向 `conversions`；`/tracking/conversions`（转化列表，`tracking:read`）、`/tracking/conversions/:conversionId`（详情）、
  `/tracking/reconciliation`（对账）、`/tracking/sync`（同步与数据质量：接口未提供，占位空态）；`/settings/webhook-tokens` → 重定向 `/settings/integrations#webhook-tokens`（`tracking:manage` 可见操作区）。
- **转化列表**：筛选（归因日 from/to 默认最近 7 天、状态、匹配状态、Offer、Campaign、测试数据〔排除（默认）/仅测试/全部〕）入 URL + 应用/清除；
  分页（后端 `page` 0 起，`size` 1–100）；列：归因日、转化时间、订单/转化 ID（+测试标记）、平台/账号、状态徽标、匹配/归因级别、Campaign/Offer 链接、佣金、金额、
  归因版本、更新时间、查看详情；空态（有筛选 → 清除筛选；无数据 → 回传到来说明）；错误重试；刷新按钮。
- **转化详情**：基本信息（含技术信息折叠：内部 ID/事件 ID/归因方式）、当前归因（版本/级别/状态/方式/窗口/模型/规则/匹配时间 + 技术信息折叠：归因记录 ID / 原始 subid / 外部标识；
  UNMATCHED 显示「暂无归因记录」）、状态历史表；`重新归因`（`tracking:manage`；低影响确认 → POST rematch `{conversionIds:[id]}` → 结果 toast + 失效查询；失败保留对话框显示错误）。
- **对账快照**：日期范围（必填，默认最近 7 天）+ Offer/Campaign/asOf 筛选入 URL；列：日期、账户/活动、Campaign/Offer 链接、花费、点击/展示、转化计数（批准/待处理/拒绝/冲正）、
  佣金（已批准；title 含统一口径与汇率）、ROAS/EPC/CPA/转化率（直接展示接口值，不回算）、状态+数据状态+完整性、标记数量（title 列出 flags/qualityFlags）、截至时间；
  空态/错误/刷新；只读。
- **Webhook 令牌**（integrations `#webhook-tokens`）：选择平台账号（`GET /network-accounts`）→「创建 / 轮换令牌」（高影响确认 + 勾选 → POST，`SecretRevealDialog` 一次性显示
  token + 回调地址 `origin + webhookPath`）→「吊销令牌」（确认 + 勾选 → DELETE 204）；**无查询当前令牌/状态的接口**，页面不展示当前令牌（提示丢失后请轮换）。
- **API 对齐（4.6.4 as-built）**：`GET /conversions`（Spring Data 形状 → `Page<T>` 适配）、`GET /conversions/{id}`、`GET /conversions/{id}/status-history`、
  `POST /conversions/rematch`、`GET /reconciliation`（dateFrom/dateTo 必填）、`POST/DELETE /network-accounts/{accountId}/webhook-token`。
- **测试**：`features/tracking/options.ts`（标签/金额/日期辅助）；`test/msw/tracking-handlers.ts`（转化 5 条含测试/UNMATCHED、详情归因与历史、对账 3 条、令牌创建/轮换/吊销；
  ws-1 OWNER 可读可写，ws-2 MEMBER 无 tracking:read → 403）；页面测试：`tracking/conversions.test.tsx`、`conversion-detail.test.tsx`、`reconciliation.test.tsx`、`settings/webhook-tokens.test.tsx`。
- **未覆盖/待接口**：`/tracking/sync`（日完整性/新鲜度/质量事件无读接口，占位）；对账 runs 列表无接口（仅 records）；对账 groupBy 未做筛选（后端参数透传保留）；归因历史多版本展示仅当前（详情接口只给 currentAttribution）；
  rematch「全部/按日期」入口未做（详情页单条）；首页首跑清单第 5 步数据接口仍 4.10 待接。
  **Known limitation（小稽台账 M-22，不阻塞 Phase A）**：`/tracking/sync` 占位（4.6.4 as-built 无 sync/质量事件读接口；reconciliation 仅 records 无 runs）；后续接口就绪后按本页结构接入。
- **负载下测试稳定性**：`test/setup.ts` `asyncUtilTimeout` 3s→5s、`vite.config.ts` `testTimeout` 15s（主队列重负载下长链路用例首屏/多查询偶发超时；小稽已认可）。

## 4.1/4.2 已落地（设置页 IA v1：我的资料 / 成员与角色 / 邀请 / 工作区 / 审计日志 / 集成与流量源）

- **路由与布局**：`/w/:ws/settings` → `/settings/profile`；`SettingsLayout`（h1 设置 + 子导航按权限过滤：我的资料〔登录即可〕、成员与角色〔members:read〕、邀请〔members:invite〕、工作区〔workspace:read〕、
  审计日志〔audit:read〕、集成与流量源〔campaigns:read〕；无权限直达 → 403 页）；通知设置 Phase B 不显示入口；旧 `/settings/traffic-sources|traffic-source-accounts|webhook-tokens` → `/settings/integrations#…` 重定向保留。
- **我的资料** `ProfilePage`：邮箱、成员状态/角色（中文）、改密/改显示名/邮箱验证状态「暂未开放」；权限码移入「技术信息（我的权限 / ID）」折叠；角色说明卡。
- **成员与角色** `MembersPage`：列表（显示名/邮箱截断+title/角色徽标中文/状态/加入时间；分页 page 0 起；`含已移除成员` 仅 members:manage）；
  操作：暂停/恢复（低影响确认，无勾选）、移除（高影响：勾选 + danger）、本人行「离开工作区」（高影响 → 成功后回 `/choose-workspace`）、
  角色（`roles:manage`；`Dialog` 多选「所有者/管理员/成员」→ 提交「全量替换」；至少 1 个角色）；409 `LAST_OWNER_PROTECTION` → 「至少保留一名所有者。」；
  变更后失效 `members` 查询与 G1 `me`（`['ws', ws, 'me']`）。
- **邀请** `InvitationsPage`：邮箱创建 → 201 `{invitationId, token, expiresAt}` → `SecretRevealDialog` 一次性显示邀请链接
  `${origin}/invite/${token}?ws=${ws}`（说明有效期/仅显示一次/丢失后重新创建）；**邀请列表/重发/撤销无列表接口（G9）→ 不做假列表**，页面注明「邀请记录查询暂未开放」。
  **接受页** `InviteAcceptPage`（`/invite/:token?ws=`，匿名可访问）：缺参数 → 邀请链接无效；未登录 → 「去登录」（`/login?next=` 回跳本页）；已登录 → 接受邀请 → 成功后进 `/w/:ws`（URL 不保留 token）；
  失败按 code 中文（无效/过期 404、已使用 409、403）。
- **工作区** `WorkspacePage`：只读名称/slug/状态徽标；修改名称/删除/转让暂未开放（不渲染入口）；技术信息折叠（工作区 ID、配置密钥「由环境变量配置（不展示值）」）。
- **审计日志** `AuditPage`（audit:read，仅 OWNER/ADMIN）：过滤（动作/操作人 ID/资源类型/资源 ID/结果〔成功/失败〕/起止时刻〔ISO-8601〕）入 URL + 应用/清除；
  分页；表（时间/操作人+类型/动作/资源/结果徽标/摘要截断/查看详情）；详情展开行：附加信息只读 JSON（`<pre>`）、关联 ID/代理运行 ID、IP、User-Agent（技术信息）；空态（无过滤 → 「暂无审计记录」；有过滤 → 清除筛选）；错误重试；刷新。
- **API** `api/members.ts`（as-built）：成员 `GET /members`（Spring Data → `Page<T>`）、`GET /members/{userId}`、`POST /{userId}/{suspend|reactivate|remove}`、`PUT /{userId}/roles {roleCodes}`；
  邀请 `POST /members/invitations {email}`、`POST /members/invitations/accept {token}`、`POST /members/invitations/{id}/revoke`（204）；审计 `GET /audit-logs`（action/actorUserId/resourceType/resourceId/outcome/from/to/page/size）、`GET /audit-logs/{id}`；
  `queryKeys.members/audit`；`statusLabels` 增补（SUCCESS/FAILURE/SUSPENDED/REMOVED/ACCEPTED/PENDING_ACCEPTANCE）。
- **测试**：MSW `test/msw/settings-handlers.ts`（成员 5〔OWNER/ADMIN/MEMBER/SUSPENDED/REMOVED〕、末位 OWNER 保护 409、邀请创建/接受/撤销、审计 3 条；ws-1 OWNER 可读可写、ws-2 MEMBER → 403）；
  页面测试：`settings/members.test.tsx`、`invitations.test.tsx`（含 `/invite/:token` 接受/无效/未登录/缺参）、`audit.test.tsx`、`profile-workspace.test.tsx`；
  既有测试同步：settings 入口断言改子导航（TSA/webhook）、routing 会话过期 next → `/settings/profile`、LaunchTasks 无账号引导链接 → `/settings/integrations#traffic-source-accounts`。
- **术语/动线**：角色中文（所有者/管理员/成员）；成员/邀请/工作区/审计日志；设置入口保持 AppShell 侧栏单入口「设置」；首跑清单第 ④ 步 `/settings/integrations#traffic-source-accounts` 不变。
- **未做/后续**：邀请列表/重发（无接口，G9）；工作区改名/删除/转让（无接口，G8/G9）；改密/改 displayName（用户拍板 Phase A 不做）；通知设置 Phase B；403 页「可折叠所需权限码」为 P2（当前 403 组件行为见 F1）。
- **P2 关闭/核对（小审 `docs/review/2026-12-30_前端设置页_代码审核.md`，P0 0/P1 0/P2 4）**：
  - P2-2 self-leave：核对 4-C 实现 —— self-leave = **同一端点 `POST /members/{userId}/remove`（userId == actor）**（`docs/feature/2026-12-29_RBAC与Workspace_成员_审计_功能总览.md` L35、`docs/usage/2026-12-29_API使用速查.md` L57/63、4-C 设计摘要 v2 L62/L97）：免 `members:manage`、须本人 membership ACTIVE、末位保护（409 `LAST_OWNER_PROTECTION`）、审计 `WORKSPACE_MEMBER_LEFT`。前端 `removeMember(ws, myUserId)` **与之一致（不升 P1）**；并补：无 `members:manage` 的本人行（ACTIVE）也显示「离开工作区」（self-leave 免 manage）。
  - P2-4 审计 IP/UA 口径：仅 `audit:read`（OWNER/ADMIN）可见，且只在详情展开行（默认折叠）出现；Phase A 内部接受，后续可按角色/脱敏收紧。
  - P2-1 G9（Known limitation）：邀请列表/重发/撤销接口缺（页面已注明）；验收手册由小产/小稽改，README 记入 Known limitation。
  - P2-3 邀请接受页负向（改 ws / 改 token / 过期 / 已用）待联调验证；错误映射已覆盖 404/409/403。

## P2 清理（小舍组件规范 / 小稽本轮 P2；commit 见下）

- **骨架屏**（`components/feedback/PageSkeleton.tsx`）：页面级首次加载（列表/详情/首屏/WorkspaceGate/RootLayout 会话恢复）由 `LoadingState` 换为 `PageSkeleton`
  （`role="status" aria-busy="true"` + `sr-only` 文案 + `aria-hidden` 占位脉冲）；`LoadingState` 仅保留用于行内/按钮旁（组件本身保留）。
- **未保存变更提醒**（`features/campaigns/UnsavedChangesGuard.tsx`）：基于 `useBlocker` + `beforeunload`；表单 `isDirty` 时路由内跳转（含切 Tab/返回/侧栏）弹确认
  「放弃未保存的更改？」（放弃并离开 / 继续编辑；低影响不勾选），刷新/关闭标签页触发浏览器提示；已接入 `CampaignOverviewPage`（编辑）与 `CampaignCreateForm`（新建独立页）。
- **复制降级**（`CampaignTrackingLinksPage` 的 CopyButton）：剪贴板不可用/失败时不再静默 → toast「复制失败，请手动选择文本后按 Ctrl+C 复制。」（SecretRevealDialog 已有选中降级）。
- **首跑清单 E2E**：`e2e/first-run.spec.ts`（page.route mock）：① 数据齐 → 4/5 已完成 + 进度条 aria-valuenow=4 + 第 5 步「稍后开放」+ 三个下一步链接（`/settings/integrations#traffic-source-accounts`、`/campaigns/camp-1?tab=launch-tasks`、`/campaigns/new`）；
  ② 接口 500 → 该步「暂时无法检查」+「重试未加载的步骤」→ 恢复 4/5。E2E 共 9 条。
- **axe 无障碍扫描**（lead 2026-12-31 批准；commit `c43e14d`）：`@axe-core/playwright@4.14.1` 加入 devDependencies（**仅测试用、不进 bundle**）；`e2e/a11y.spec.ts` 对 **11 个 F1–F4 关键页**
  （登录/选择工作区/首页首跑清单/平台账号/Campaigns 列表/Campaign 详情概览/转化列表/我的资料/成员与角色/审计日志/集成与流量源）跑 axe（WCAG 2.0/2.1 A+AA 标签；best-practice 不计入阻断），断言 0 violations；
  结果 **E2E 11 passed**；扫描发现并修 3 处对比度：首跑清单当前步骤高亮 `bg-accent/40`→`bg-card border-primary/60`、Campaign 标签 chip 与成员角色 chip `text-muted-foreground`→`text-foreground`。
  **追加 F5 扫描（2026-12-31 小稽 P2，同一 a11y 用例内顺序扫）**：`/analytics/overview`、`/analytics/performance`、`/analytics/exports`（列表）、`/analytics/exports?status=FAILED`（空态）、`/analytics/overview?dateFrom=1999-01-01`（错误态）、`/analytics/revenue`（R3-05 门禁）、`/analytics/anomalies`（占位）、`/commission/as-of`（R3-02 门禁）、`/commission/transactions`（占位）、`/w/ws-2/analytics/overview`（MEMBER 403）、`/w/ws-1/no-such-page`（404）→ 0 violations；`TableWrapper` 加 `tabIndex={0}`（横向滚动区域可键盘聚焦，WCAG 2.1.1）。
  结果已写入 `docs\test\2026-12-30_前端_F1-F6_测试基线.md` §8（待小测升 v0.8 并入表格）；证据 `queue/light/done/fe_087_axe.out`、`queue/light/done/fe_110_f5export.out`（本轮）。
- 既有 P2 已关闭：F2 表单 `aria-describedby`（28 字段：24 个有 aria-invalid 的字段 + 4 个无 aria-invalid 的字段〔账号状态 / Offer 币种 / Offer 条款链接〕）、self-leave 核对 4-C（不升 P1）、Pagination 页码跳转、审计 IP/UA 口径、G9 Known limitation（见上）。
- 首跑清单 E2E 另含 **MEMBER 只读**用例（Beta 工作区：3/5 已完成、无按钮/链接、「由管理员完成」、「稍后开放」）→ E2E 共 10 条。
- F5 规划：`dev-fe/logs/2026-12-31_F5规划_小前.md`（4.7/4.10 页面/权限/预期 API/门禁 R3-02·R3-05/待确认清单；含 4.10 refresh Phase A 同步 200 契约预告）；门禁未关前不做利润披露/as-of 页面。

## F5：Commission 只读占位（4.7 待接口）+ Analytics 概览/指标卡/表现页/导出（4.10.1/4.10.2/4.10.4/4.10.6 实际 API）；as-of / 收入仍门禁禁用态

- **路由骨架**（设计 §4.2 L189-190；`RequirePermission`：`commission:read` / `analytics:read`，OWNER/ADMIN；MEMBER/无权限 → 403）：
  - `/w/:ws/commission` → `/commission/transactions`；子导航：分录 / 事实 / 结算单（含 `settlements/:settlementId` 占位）/ 调整 / 截至报表 / 对账（**全部占位，4.7 接口未落**）；
  - `/w/:ws/analytics` → `/analytics/overview`；子导航：概览 / 表现 / 收入 / 异常 / 导出。
  - 布局 `CommissionLayout` / `AnalyticsLayout`；占位页 `ModulePlaceholderPage`（用户语言「稍后开放」）。
- **Analytics 概览 v1（`AnalyticsOverviewPage`，已接 main 的 4.10.1/4.10.2 实际 API）**：
  - 数据新鲜度：`GET /workspaces/{ws}/analytics/data-freshness` → 三源（费用/转化/收入）最近成功、最大指标日、延迟、状态 + 整体「需要刷新/数据新鲜」；
  - 手动刷新：`POST /workspaces/{ws}/analytics/refresh`（**Phase A 同步返回 200**，响应 `{refreshRunId,status}`；不自动轮询）→ 窗口开始/结束（可选，留空服务端默认）；409 `ANALYTICS_REFRESH_IN_PROGRESS` → 「已有刷新正在执行，请稍后再试。」；400 → 窗口参数无效提示；成功后失效新鲜度 + 刷新记录并 toast；**仅 `analytics:manage` 显示按钮**（只读提示「手动刷新需要管理权限」）；
  - 刷新记录：`GET /refresh-runs`（Spring 分页，`Pagination`）；时间/触发/状态（SUCCEEDED 成功、PARTIAL 部分、FAILED 失败、RUNNING 运行中、QUEUED 排队中）/窗口/结果（成功 x/共 y 天、失败 z、写入行数、errorSummary）/记录 ID；空态；
  - 显示设置：`GET/PUT /settings`（displayTimezone + weekStart 1–7，周一起）；`analytics:manage` 可编辑保存，否则只读；400 → 中文提示；
  - **核心指标卡（4.10.4 `GET /overview`；`features/analytics/report.tsx` 公共展示）**：时间窗/币种筛选（默认最近 30 天）；`meta.dataState` 四态（FINAL 最终 / PROVISIONAL 暂定 / PARTIAL 部分 / UNKNOWN 未知）+ `meta.flags`（词典 v1.1：`FX_MISSING` 汇率缺失、`MULTI_CURRENCY` 多币种、`MISSING_MAPPING` 缺少映射、`MISSING_METRICS` 缺少花费数据、`NO_COST_CURRENCY` 缺少费用币种、`UNMATCHED_EXCLUDED` 含未归因转化（已排除）；4.6.4 对账 flag 同表：状态被冲正/未过截止时间/当日数据不完整/数据陈旧/账户已断开；不出现 `MISSING_FX` 与旧 flag）+ `meta.disclosure` **原样展示**（R3-05，不自拼）+ 时间窗/币种/公式版本/时区说明/刷新信息；
    无 `currency` 时顶层 totals/kpis 为 null → 用 `byCurrency[]` 按币种分别展示（**不跨币种合计**）；指定币种 → 单币种 KPI；NULL → 「—」（**不显示 0 充数**）；金额字符串仅展示格式化（不做金额汇总/换算；展示四舍五入到 2 位小数）、CTR/CVR 百分比、ROAS/ROI 两位小数；贡献毛利（估算）注明「不是净利润，未含其他成本」；未进 KPI 的待处理/已拒绝/已冲正/未归因另列；空范围 → 空态 + 数据状态「未知」；400 → 「查询参数无效…」；客户端校验开始≤结束；
  - **表现页（4.10.4 `GET /performance`，`AnalyticsPerformancePage`，路由 `/analytics/performance` 替换占位）**：维度（按 Campaign / Offer / 渠道 / 内容，默认 Campaign）+ 开始/结束日期 + 币种（可选）+ **排序字段（后端 sortBy 白名单：cost/clicks/impressions/conversions_approved/conversions_pending/commission_approved/commission_pending/roas/epc/cpa/cvr/ctr/contributionMargin；默认 cost）+ 排序顺序（降序/升序，默认降序；NULL 排最后，同后端 compareNullable）** → 服务端分页表（维度/币种/花费/点击/展示/已批准转化/已批准佣金/CTR/CVR/ROAS/ROI/贡献毛利（估算））+ `Pagination`；Campaign 行 → `/w/:ws/campaigns/:id` 链接；meta/flags/disclosure 同概览；空态/错误/400 中文；不自动轮询；**筛选（groupBy/dateFrom/dateTo/currency）、排序（sortBy/order）、分页（page/size）全部入 URL（`useUrlQuery`，默认值从 URL 删除；刷新/分享/前进后退保留）**；
  - **概览 KPI 筛选（dateFrom/dateTo/currency）同样入 URL**（URL 为状态权威；清除筛选同时清 URL、回到按币种分列展示）；
  - **导出页（4.10.6 `AnalyticsExportsPage`，`/analytics/exports`，路由守卫 `analytics:export`；子导航「导出」仅 `analytics:export` 可见）**：创建导出（报表类型仅 `OVERVIEW_TREND` 概览趋势 / `CAMPAIGN_PERFORMANCE` Campaign 表现；`dateFrom+dateTo` 必填 ≤366 天、`currency` 可选 3 位；客户端校验中文；同一次提交复用 `Idempotency-Key`，改表单换新；`POST /exports` → **202** `{exportId,status:QUEUED}` → toast + 任务入列表；400 → 导出参数无效、**429 `ANALYTICS_EXPORT_QUOTA_EXCEEDED` → 「今日导出配额已用完（或并发导出任务过多），请稍后再试。」**、403 → 没有导出权限）+ 任务列表（状态筛选/分页入 URL；**不自动轮询**：`刷新列表` / 单任务 `刷新状态`（`GET /exports/{id}`）；空态；行：创建时间/类型/参数/状态徽标〔排队中·生成中·已完成·失败·已过期〕/结果〔行数·文件大小·已下载次数·失败原因：ROW_LIMIT_EXCEEDED→行数超上限、EXPIRED→文件已过期〕/过期时间/操作）+ 下载 CSV（`fetch` + JWT → `Blob` → 保存；**token 不进 URL**；`Content-Disposition` 文件名；`analytics:export`；**409 中文**：`ANALYTICS_EXPORT_NOT_READY` 尚未完成、`ANALYTICS_EXPORT_FAILED` 失败、`ANALYTICS_EXPORT_EXPIRED` 已过期〔保留 7 天〕、404 不存在；下载后失效列表刷新已下载次数）；R3-05 披露由后端 CSV 文件头 `#` 行与 `formula_version/data_state/flags` 列承载（页面注明消费方跳过 `#` 行）；
  - **异常页仍占位**（4.10.5 未合入）；**收入页仍门禁**（R3-05）；**as-of 仍门禁**（R3-02）。
- **门禁禁用态（不变）**：`/commission/as-of`（R3-02：口径〔业务发生时间 vs 记录时间〕确认中，不展示任何试算数字）；`/analytics/revenue`（R3-05：利润口径确认中，不展示利润相关指标）。
- **API 模块**：`src/api/analytics.ts`（freshness/refresh-runs/refresh/settings + 4.10.4 `getAnalyticsOverview` / `getAnalyticsPerformance` + 4.10.6 `createAnalyticsExport`〔Idempotency-Key〕/`listAnalyticsExports`/`getAnalyticsExport`/`downloadAnalyticsExport`〔fetch + JWT → Blob；401 refresh 一次；ProblemDetail → ApiError〕，DTO 对齐 backend `analytics/web` + `AnalyticsReportViews`/`AnalyticsExportViews`）；`src/features/analytics/report.tsx`（ReportMetaBar/ReportDisclosure/MetricGrid）与 `format.ts`（formatDecimal/formatMoney/formatRatio(Percent)/formatCount/reportStateVariant；**helpers 独立文件，react-refresh lint -6**）；`queryKeys.analytics.*`（+overview/performance/exportsAll/exports/exportJob）；`statusLabels` 增补刷新触发/来源标签 + dataState + flags 中文（词典 v1.1 定稿）。
- **测试**：MSW `test/msw/analytics-handlers.ts`（store：freshness/runs/settings + 4.10.4 overview/performance 夹具〔USD 带 FX_MISSING → EPC/ROAS/ROI/贡献毛利 null；CNY 正常负数；空范围 → UNKNOWN；400；performance 支持 sortBy 白名单+desc+NULL 排最后〕+ 4.10.6 exports 夹具〔exp-1 SUCCEEDED / exp-2 RUNNING→单查后 SUCCEEDED / exp-3 FAILED ROW_LIMIT_EXCEEDED / exp-4 EXPIRED；POST 校验 + 幂等键复用；下载 CSV（BOM+#披露行+data_state/flags 列）；409 NOT_READY/FAILED/EXPIRED；404〕；reset 入 setup）；`analytics-overview.test.tsx` **11 项**（渲染/手动刷新 200/409/只读/保存设置 + KPI：byCurrency 分组 NULL「—」不跨币种合计/选币种单币种/空态与倒置校验/URL 状态（?currency=USD 初始 + 清除）/边界（单边日期 + currency 小写按大写、清除清 URL）/接口 400 中文）；`analytics-performance.test.tsx` **8 项**（Campaign 行+链接+分页/meta；切 Offer 维度；空态+倒置；**排序控件（cost→clicks 降/升、roas 升序 NULL 最后）**；**URL 状态（?sortBy=clicks&order=asc 初始、应用写回/默认值删除）**；边界（size 非法/负页码回退、currency 小写→大写）；单边日期（只填开始/只填结束，另一边服务端默认）；接口 400 中文）；`analytics-exports.test.tsx` **4 项**（创建+校验+202 入列表；下载→toast+已下载次数+409 NOT_READY/EXPIRED 中文；刷新状态 RUNNING→SUCCEEDED + 状态筛选入 URL；429 配额中文 + 空态）；URL 的 `currency` 读取即转大写、写入也大写；`f5-gates.test.tsx` 同步；fixture `OWNER_PERMISSIONS` 含 `analytics:read/export/manage`（MEMBER 仍无 → 403）；`routing.test` 同步（OWNER 导航出现 Analytics；Commission 仍未种子）。
- **未做（等后续 4.10 接口 + 门禁）**：anomalies（4.10.5）、revenue（R3-05 + 4.10.3 待 4.7）、timeseries 页、4.7 Commission 业务页（等 4.7 接口）；as-of（R3-02 关闭后）；收入/利润披露（R3-05 关闭后）。
- 规划文档：`dev-fe/logs/2026-12-31_F5规划_小前.md`。

## i18n（中英切换）+ 时区自动（设计 16 v1.4；全量 B1–B4，2027-01-02）

- **架构**（无第三方库）：`src/i18n/zh-CN.ts`（`as const` 字典，`MessageKey`）、`en.ts`（`Record<MessageKey,string>` → 缺/多 key 编译期报错）、`index.ts`（`Locale`、`normalizeLocale`、`browserLocale`/`detectLocale`、`tFor`/`t` 模板 `{param}` 插值、缺 key 回退 zh-CN → key + `console.warn`、`currentLocale`、`persistLocale`、`initLocale`）、`storage.ts`（`ao.lang`：localStorage → sessionStorage → 内存降级）、`I18nProvider.tsx`（`useI18n()`/`useT()`；`setLocale` 即时生效不刷新、写 `ao.lang`、`<html lang>`、**不失效 queryClient**；`storage` 事件跨标签同步；无 Provider 时 fallback 用模块级当前语言 → 单组件测试可用）、`useDocumentTitle.ts`（`<title> · AffiliateOS`，随语言更新）。
- **默认语言**：`ao.lang` 优先；否则 `navigator.languages[0] ?? navigator.language` 以 `zh` 开头 → `zh-CN`，其余 → `en`（设计 §6.6）。
- **切换入口**：① 顶栏（`AppShell`：`中文 | English` 双按钮，`aria-pressed`，`role=group aria-label=Change language`）；② 设置 › 我的资料 ›「偏好」卡（语言 + 显示时区 + 恢复自动）。两处同一 store；切换即时、无需刷新。
- **时区自动/覆盖**（`src/i18n/timezone.ts`）：默认自动 = 浏览器 IANA（`Intl.DateTimeFormat().resolvedOptions().timeZone`；不可用 → UTC）；手动覆盖持久化 `ao.tz`（`'AUTO'` 或缺省=自动；非法 IANA 拒绝并回自动）；优先级 **手动覆盖 > 浏览器自动**（与 小产 v1 §3.2 T4 对齐：`display_timezone` 是报表口径设置，**不改 UI 时间戳显示**；报表请求按 settings 值——不在此展示层）；顶栏显示时区徽标（`UTC+08:00 · Asia/Shanghai`，点击打开对话框：自动/IANA 下拉/保存）；设置页偏好卡另有「恢复自动」。浏览器时区变更在下次加载/刷新生效（不做定时监听，T5）。**业务口径不变**：API 仍 UTC/ISO，`LocalDate`（指标日/生效日等）不转时区、原样 `YYYY-MM-DD`。
- **格式化**（`src/lib/format.ts`）：`formatDateTime` = `Intl.DateTimeFormat(locale, {timeZone, 24h}).formatToParts` → `YYYY-MM-DD HH:mm:ss`（默认当前语言 + 显示时区）；`formatDateTimeWithZone`（+`UTC+8` 标注）、`timeZoneOffsetLabel`、`formatNumber`（Intl）、`formatRelativeTime`（`Intl.RelativeTimeFormat`）、`textOrDash` 不变；**金额仍为 API 字符串（不做浮点运算/换算）**。
- **错误/状态双语**：
  - `errorMessages.ts`：保留中文 `errorMessages`/`genericStatusMessages`，新增 `errorMessagesEn`/`genericStatusMessagesEn` + `NETWORK_ERROR`；`problemMessage(code,status,detail,locale?)` 按当前语言（`getCurrentLocale()`）；英文**不使用后端中文 detail**（未知 code → 通用英文文案；技术详情只放 code）；中文保留历史 detail 兜底（既有测试兼容）。`api/client.ts` 网络错误走 `NETWORK_ERROR`。
  - `statusLabels.ts` **分表**（词典 v1.2）：`STATUS_LABELS(_EN)`、`DATA_STATE_LABELS(_EN)`、`FLAG_LABELS(_EN)`（词典 v1.1）、`ANOMALY_RULE_LABELS(_EN)`（**与 FLAG 分表：rule `MISSING_FX` ≠ flag `FX_MISSING`**）、`ANOMALY_STATUS_LABELS(_EN)`（OPEN 待确认/Open…）、`SEVERITY_LABELS(_EN)`、`METRIC_CODE_LABELS(_EN)`、`RESOURCE_TYPE_LABELS(_EN)`、`ROLE_LABELS(_EN)`；访问函数 `statusLabel/statusBadgeText/roleLabel/dataStateLabel/flagLabel/anomalyRuleLabel/anomalyStatusLabel/severityLabel/metricCodeLabel/resourceTypeLabel(value, locale?)`（默认当前语言；未知回退原值；`statusLabel` 兼容回退 dataState，不向 flags/anomaly 混用）。`StatusBadge`/`ReportMetaBar` 用 locale 订阅。
- **B1 已翻译**（英文模式即生效；其余页面 B2–B4 继续）：`AppShell`（导航/顶栏/跳过链接/多标签提示/语言+时区控件/时区对话框）、`RootLayout`、`LoginPage`、`ChooseWorkspacePage`、`ForbiddenPage`、`NotFoundPage`、`ModulePlaceholderPage`（「模块待上线」）、`ProfilePage`（全部 + 偏好卡）、`Pagination`、`ErrorState`、`SecretRevealDialog`、`ConfirmDialog`（默认按钮/「我已了解后果」）、`UnsavedChangesGuard`、`StatusBadge`、`WorkspaceGate`、`HomeRedirect`、`ReportMetaBar`（dataState/flags 标签）。
- **B2–B4 已补齐（2027-01-02，分支 feat/frontend；Go-Live 先中文版，i18n 走 v1.4/v10 补充）**：
  - Analytics 5 页（Overview/Performance/Exports/Revenue 门禁）+ ReportDisclosure 英文模板（R3-05 同义、含否定句/排除项、中文原文 `<details>` 折叠）与 ReportMetaBar/MetricGrid；`analytics.report.timezoneNoteEn`（后端 `meta.timezoneNote` 为中文，en 用前端英文模板展示，zh 原样）；
  - 设置 6 分区（Members/Invitations/Workspace/Audit/Integrations + 流量源账号一次性 pushToken 弹窗 + Webhook 令牌一次性弹窗）；Register/VerifyEmail/Resend/InviteAccept/WorkspaceHome/首跑清单；Affiliate 全页 + RuleForm/options/credentials；Campaign 全页（Layout/List/Mappings/Create/Overview/AdGroups/Placements/LaunchTasks/TrackingLinks + options locale：targetTypeLabel/formatTarget/campaignActionMeta）；Tracking 4 页 + CommissionAsOf + router 7 个占位页（ModulePlaceholderPage titleKey/descriptionKey）+ Tracking/Commission 布局；凭据/费率/同步/归因级别/动作 meta 等 options 标签双语（`getCurrentLocale()`）；
  - 校验 i18n：`i18n/validate.ts`（zh 源精确表 + 模板规则 → en；zh 原样） + `i18n/zodResolver.ts`（`localizedZodResolver`，16 处表单替换；resolver 调用时取当前语言）；`credentials.ts` 校验错误走 `tFor(getCurrentLocale())`；默认加载文案（Button loading / PageSkeleton / LoadingState）双语；
  - `P2⑩` 分析页显示时区：`features/analytics/timezone.ts` `useAnalyticsTimeZone()` = 手动覆盖 ao.tz > 报表显示设置 displayTimezone（非 AUTO/空 → 按其值）> 浏览器 IANA（仅分析页，不驱动全站 UI）；显示设置「显示时区」改 Select：首项「自动（浏览器时区）· 当前浏览器 IANA」（提交浏览器 IANA；后端 ZoneId.of 不接受 AUTO）+ IANA 列表；
  - 门禁：`e2e/a11y.spec.ts` 新增英文全站用例（登录→首页/affiliate/campaigns/tracking/设置 6 页/analytics 5 页+空/错误态/commission 占位/403/404；每页 axe 0 violations + 中文残留扫描：`body.innerText` 去除白名单「中文」语言按钮后不得含 CJK）；`SecretRevealDialog.test.tsx`（P2②：关闭卸载后 DOM 无 secret、不写 storage/console、clipboard 失败降级提示、ESC 不关闭）；vitest 42 文件/225；E2E 15；
  - 已知且有意保留：`features/{auth,affiliate,campaigns}/schemas.ts` 的中文 message 为 zh 源（en 由 resolver 层翻译；直接 safeParse 仍 zh，单测不变）；`lib/statusLabels.ts` / `features/*/options.ts` / `i18n/validate.ts` 为词表本身；代码注释保持中文；后端返回的 disclosure/timezoneNote/错误 detail 等以后端为准（en 用前端模板/英文表，不翻译后端 detail 正文）；recalc 计数等仅 API 字段不展示即不译；英文残留扫描的白名单仅「中文」语言切换按钮。
- **测试/门禁**：`src/test/setup.ts` 每个用例前置 `ao.lang=zh-CN` + 清 `ao.tz` + `setCurrentLocale('zh-CN')`（既有 207 项断言中文不变）；`playwright.config.ts` `use.locale='zh-CN'`（既有 E2E 11 条不变）；新增 `src/i18n/i18n.test.tsx`（字典 key 一致性、检测/归一化、tFor 插值/回退、html lang、状态/标签双语 + 分表、错误双语、Intl 时区/DST/相对时间/数字、时区存储/非法回退/徽标、Provider 即时切换/持久化/跨标签/默认语言）；新增 `e2e/i18n.spec.ts`（en-US 默认英文 → 切中文/回英文 + 持久化刷新；America/Los_Angeles 时区徽标 + 手动覆盖 Asia/Shanghai 持久化 + 恢复自动）；`e2e/a11y.spec.ts` 追加英文 describe（EN 登录/选择工作区/我的资料含语言时区控件 axe 0 violations）。
- **文档**：清单 `dev-fe/logs/2026-12-31_i18n_组件接口清单_小前.md`；任务单 `docs/audit/任务单/T-2026-12-31-01_WebConsole_i18n_时区自动.md`。

## 未落地（F2 之后 / 待接口）

- 邀请接受（`/invite/:token`）、成员/邀请/角色管理页（4.1/4.2 已落 API；随 F1 后续或下一批）；
- **G1 真实后端联调**：`GET /workspaces/{ws}/me` 已合入 main（`eedc54e` / `9df388b`）；真实后端 4.3 契约冒烟见 `dev-fe/logs`（主队列脚本）；
  角色/成员变更后 G1 失效重取（收到 403 时已可手动重试；自动失效重取待成员页）；
- 改密/改资料/忘记密码 API 缺（G8）→ 页面只读 + “暂未开放”；
- Refresh 状态机的多标签/复制标签真实浏览器并发 E2E（F6）；目前单测覆盖单飞/轮换/失败/登出/跨标签 storage 事件；
- 业务模块（F3–F5：Campaigns/Tracking/Commission/Analytics）；MSW 仅测试环境，生产构建不含 msw。
- 4.3 细化项（F2 骨架之外）：凭证表单未按 network 的 adapter schema 区分字段（当前为通用 key/value，值按字符串提交；后端允许 string/number/boolean）；
  列表排序仅默认（createdAt desc）；无「凭证最近更新时间」单独展示（仅接口返回的 credentialStatus）；审计反馈仅 toast/成功态（无审计列表 API）。
  4.3 的 Offer/Program 更新为“可空字段部分更新”（空串提交后由后端归一为 null），不支持清空 externalProgramId（后端 UpdateProgramRequest 无该字段）。
  E2E 已补 1 条 4.3 流程（`e2e/affiliate.spec.ts`，page.route mock；E2E 共 7 条）；G1 真实联调与 F3 后续见日志。

## 安全约定（必须遵守）

- access token 只存内存（`session.ts`），**不写** localStorage / sessionStorage / URL / 日志；
- refresh token 只按设计 v1.1 §3.4 存 `localStorage["ao.refresh"]`（sessionStorage 仅降级），
  不进入任何日志、错误消息、URL；广播只走同源 BroadcastChannel；
- `VITE_*` 只放公开配置；任何密钥 / token / 私钥一律不得进入前端代码或构建产物；
- 401 → 最多一次 refresh + 一次重放；403 不触发 refresh；refresh 请求自身不重试；
- 测试 mock 仅测试环境（Vitest 的 MSW、Playwright 的 `page.route`）；生产构建不包含任何 mock 或回执模拟；
- 不引入第三方 CDN、外部字体、统计脚本（CSP：`default-src 'self'`，由 Nginx 下发）。

## 约定

- 路径别名 `@/` → `src/`；import 顺序：外部包 → `@/` 绝对别名 → 相对路径。
- 所有 workspace 作用域 query key 必须以 `['ws', workspaceId, ...]` 开头（`src/lib/queryKeys.ts`）。
- 新增 shadcn/ui 组件用 CLI 或按源码提交到 `src/components/ui/`（不要引远程 CDN）。
- 提交：conventional commit；只提交 `frontend/` 内文件；`package-lock.json` 必须入库。
- 测试渲染完整应用用 `src/test/render-app.tsx`（`createMemoryRouter(appRoutes)` + `RouterProvider` 从 `react-router` 导入——
  与组件同一模块实例；`main.tsx` 的浏览器入口用 `react-router/dom` 的 `RouterProvider`）。
