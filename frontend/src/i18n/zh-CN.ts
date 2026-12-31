/**
 * 中文字典（设计 16 v1.4 §6.6：强类型轻量字典；en 必须同 key，见 en.ts 的类型约束）。
 * key 命名：<area>.<name>；不在句子拼接（用 {param} 模板）。
 */
export const zhCN = {
  'common.loading': '加载中…',
  'common.retry': '重试',
  'common.loadingWorkspaces': '正在加载工作区…',
  'common.loadWorkspacesFailed': '加载工作区失败',
  'common.loadingPermissions': '正在加载工作区权限…',
  'common.loadPermissionsFailed': '加载工作区权限失败',
  'common.restoringSession': '正在恢复会话…',

  'nav.home': '首页',
  'nav.affiliate': 'Affiliate',
  'nav.campaigns': 'Campaigns',
  'nav.tracking': 'Tracking',
  'nav.commission': 'Commission',
  'nav.analytics': 'Analytics',
  'nav.settings': '设置',

  'shell.skipToMain': '跳到主要内容',
  'shell.navAria': '主导航',
  'shell.navHint': '导航按你的权限显示；没有权限的模块不会出现。',
  'shell.multiTabWarning': '多标签页会话未启用：当前浏览器无法共享登录状态，新标签页需要重新登录。',
  'shell.languageAria': '切换语言',
  'shell.timezoneAria': '更改显示时区',
  'shell.timezoneTitle': '显示时区',
  'shell.timezoneDesc':
    '时间戳按所选时区显示（含夏令时）；业务日期（如指标日）仍按源账户本地日，不随此设置改变。',
  'shell.save': '保存',
  'shell.cancel': '取消',
  'timezone.auto': '自动（浏览器时区）',

  'auth.login.title': '登录',
  'auth.login.desc': '使用工作邮箱登录 AffiliateOS 运营控制台',
  'auth.login.expired': '会话已过期，请重新登录。',
  'auth.login.email': '邮箱',
  'auth.login.password': '密码',
  'auth.login.submit': '登录',
  'auth.login.noAccount': '没有账号？去注册',
  'auth.login.forgot': '忘记密码？请联系管理员',
  'auth.login.forgotTitle': '暂未开放',
  'auth.login.failed': '登录失败，请稍后重试',
  'auth.login.checking': '正在确认登录信息…',

  'auth.choose.title': '选择工作区',
  'auth.choose.myWorkspaces': '我的工作区',
  'auth.choose.desc': '点击进入；可访问的工作区列表由后端按成员返回。',
  'auth.choose.empty': '还没有工作区，在下方创建第一个吧。',
  'auth.choose.createTitle': '创建工作区',
  'auth.choose.createDesc': '新工作区由你担任所有者。',
  'auth.choose.name': '工作区名称',
  'auth.choose.submit': '创建工作区',
  'auth.choose.createFailed': '创建工作区失败，请稍后重试',

  'auth.forbidden.title': '无权限访问',
  'auth.forbidden.desc': '当前账号没有访问该页面或执行该操作的权限。如需开通，请联系工作区管理员。',
  'auth.notFound.title': '页面不存在',
  'auth.notFound.desc': '你访问的页面不存在，或链接已失效。',
  'auth.backHome': '返回首页',

  'placeholder.comingSoon': '模块待上线',

  'secret.shownOnce': '一次性 {label} 已显示',
  'secret.warning': '仅显示一次，关闭后不可再查看；请立即保存到安全位置。',
  'secret.copy': '复制',
  'secret.copied': '已复制',
  'secret.manual': '已选中内容，请按 Ctrl+C 复制。',
  'secret.savedClose': '我已保存（关闭）',

  'confirm.ack': '我已了解后果',
  'confirm.confirm': '确认',
  'confirm.cancel': '取消',

  'unsaved.title': '放弃未保存的更改？',
  'unsaved.desc': '当前表单有未保存的修改；离开后这些修改会丢失。',
  'unsaved.discard': '放弃并离开',
  'unsaved.keep': '继续编辑',

  'error.title': '出错了',
  'error.techDetails': '技术详情',
  'error.code': '错误码：{code}',

  'pagination.summary': '共 {total} 条 · 第 {from}–{to} 条',
  'pagination.perPage': '每页',
  'pagination.perPageAria': '每页条数',
  'pagination.option': '{n} 条',
  'pagination.prev': '上一页',
  'pagination.next': '下一页',
  'pagination.jumpAria': '跳至页码',
  'pagination.pagePlaceholder': '页码',
  'pagination.ofTotal': '/ {n} 页',
  'pagination.jump': '跳转',

  'profile.title': '我的资料',
  'profile.desc': '只读展示；改密 / 改显示名 / 邮箱验证状态查询暂未开放',
  'profile.email': '邮箱：{email}',
  'profile.membership': '成员状态：{status}；角色：{roles}',
  'profile.notAvailable':
    '修改密码、修改显示名称、邮箱验证状态查询：暂未开放（需要时请联系工作区管理员）。',
  'profile.techInfo': '技术信息（我的权限 / ID）',
  'profile.workspaceId': '工作区 ID：{id}',
  'profile.userId': '用户 ID：{id}',
  'profile.permissions': '可用权限：共 {n} 项',
  'profile.rolesTitle': '我所在的角色',
  'profile.rolesDesc': '角色决定你能看到的模块与可执行的操作（实际权限以后端校验为准）',
  'profile.roleOwner': '所有者：管理工作区、成员与角色、邀请、全部业务模块。',
  'profile.roleAdmin': '管理员：协助管理成员与角色、邀请与业务模块（具体以管理员分配的权限为准）。',
  'profile.roleMember': '成员：查看与操作被授权的业务模块；成员管理类操作不可用。',
  'profile.listSeparator': '、',

  'prefs.title': '偏好',
  'prefs.desc': '语言与显示时区（仅保存在本浏览器；不改变业务口径）。',
  'prefs.language': '语言',
  'prefs.languageZh': '中文',
  'prefs.languageEn': 'English',
  'prefs.timeZone': '显示时区',
  'prefs.restoreAuto': '恢复自动',
  'prefs.note':
    '时间戳按所选时区显示（含夏令时）；业务日期（如指标日）按源账户本地日，不随此设置改变。',
} as const;

export type MessageKey = keyof typeof zhCN;
