import type { MessageKey } from './zh-CN';

/** English dictionary（必须覆盖 zhCN 的全部 key：缺 key/多 key 编译期报错）。 */
export const en: Record<MessageKey, string> = {
  'common.loading': 'Loading…',
  'common.retry': 'Retry',
  'common.loadingWorkspaces': 'Loading workspaces…',
  'common.loadWorkspacesFailed': 'Failed to load workspaces',
  'common.loadingPermissions': 'Loading workspace permissions…',
  'common.loadPermissionsFailed': 'Failed to load workspace permissions',
  'common.restoringSession': 'Restoring your session…',

  'nav.home': 'Home',
  'nav.affiliate': 'Affiliate',
  'nav.campaigns': 'Campaigns',
  'nav.tracking': 'Tracking',
  'nav.commission': 'Commission',
  'nav.analytics': 'Analytics',
  'nav.settings': 'Settings',

  'shell.skipToMain': 'Skip to main content',
  'shell.navAria': 'Main navigation',
  'shell.navHint': 'Navigation follows your permissions; modules you cannot access are hidden.',
  'shell.multiTabWarning':
    'Multi-tab sessions are unavailable: this browser cannot share the sign-in state, so new tabs will need to sign in again.',
  'shell.languageAria': 'Change language',
  'shell.timezoneAria': 'Change display time zone',
  'shell.timezoneTitle': 'Display time zone',
  'shell.timezoneDesc':
    'Timestamps are shown in the selected time zone (including DST). Business dates (such as metric dates) stay in the source account local date.',
  'shell.save': 'Save',
  'shell.cancel': 'Cancel',
  'timezone.auto': 'Auto (browser time zone)',

  'auth.login.title': 'Sign in',
  'auth.login.desc': 'Sign in to the AffiliateOS console with your work email',
  'auth.login.expired': 'Your session has expired. Please sign in again.',
  'auth.login.email': 'Email',
  'auth.login.password': 'Password',
  'auth.login.submit': 'Sign in',
  'auth.login.noAccount': 'No account yet? Create one',
  'auth.login.forgot': 'Forgot password? Contact your administrator',
  'auth.login.forgotTitle': 'Not available yet',
  'auth.login.failed': 'Sign-in failed. Please try again.',
  'auth.login.checking': 'Checking your sign-in…',

  'auth.choose.title': 'Choose a workspace',
  'auth.choose.myWorkspaces': 'My workspaces',
  'auth.choose.desc': 'Select one to continue. The list is based on your memberships.',
  'auth.choose.empty': 'No workspaces yet. Create your first one below.',
  'auth.choose.createTitle': 'Create workspace',
  'auth.choose.createDesc': 'You will be the Owner of the new workspace.',
  'auth.choose.name': 'Workspace name',
  'auth.choose.submit': 'Create workspace',
  'auth.choose.createFailed': 'Failed to create workspace. Please try again.',

  'auth.forbidden.title': 'No access',
  'auth.forbidden.desc':
    "Your account doesn't have permission to view this page or perform this action. Contact your workspace administrator if you need access.",
  'auth.notFound.title': 'Page not found',
  'auth.notFound.desc': "This page doesn't exist or the link is no longer valid.",
  'auth.backHome': 'Back to home',

  'placeholder.comingSoon': 'Coming soon',

  'secret.shownOnce': '{label} shown once',
  'secret.warning':
    "This value is shown only once and can't be viewed again after closing. Save it to a secure location now.",
  'secret.copy': 'Copy',
  'secret.copied': 'Copied',
  'secret.manual': 'Selected — press Ctrl+C to copy.',
  'secret.savedClose': "I've saved it (close)",

  'confirm.ack': 'I understand the consequences',
  'confirm.confirm': 'Confirm',
  'confirm.cancel': 'Cancel',

  'unsaved.title': 'Discard unsaved changes?',
  'unsaved.desc': "This form has unsaved changes. They'll be lost if you leave.",
  'unsaved.discard': 'Discard and leave',
  'unsaved.keep': 'Keep editing',

  'error.title': 'Something went wrong',
  'error.techDetails': 'Technical details',
  'error.code': 'Error code: {code}',

  'pagination.summary': '{total} total · Showing {from}–{to}',
  'pagination.perPage': 'Per page',
  'pagination.perPageAria': 'Items per page',
  'pagination.option': '{n} per page',
  'pagination.prev': 'Previous',
  'pagination.next': 'Next',
  'pagination.jumpAria': 'Jump to page',
  'pagination.pagePlaceholder': 'Page',
  'pagination.ofTotal': '/ {n} pages',
  'pagination.jump': 'Go',

  'profile.title': 'Profile',
  'profile.desc':
    'Read-only. Changing password, display name, or checking email verification status is not available yet',
  'profile.email': 'Email: {email}',
  'profile.membership': 'Membership status: {status}; roles: {roles}',
  'profile.notAvailable':
    'Changing password, display name, or checking email verification status is not available yet. Contact your workspace administrator if needed.',
  'profile.techInfo': 'Technical details (my permissions / IDs)',
  'profile.workspaceId': 'Workspace ID: {id}',
  'profile.userId': 'User ID: {id}',
  'profile.permissions': 'Permissions: {n} in total',
  'profile.rolesTitle': 'My roles',
  'profile.rolesDesc':
    'Roles decide which modules you see and which actions you can take. Actual permissions are enforced by the backend.',
  'profile.roleOwner':
    'Owner: manage the workspace, members and roles, invitations, and all business modules.',
  'profile.roleAdmin':
    'Admin: help manage members and roles, invitations, and business modules (subject to the permissions assigned by an admin).',
  'profile.roleMember':
    'Member: view and work with authorized modules; member management is not available.',
  'profile.listSeparator': ', ',

  'prefs.title': 'Preferences',
  'prefs.desc':
    'Language and display time zone (stored in this browser only; business semantics are unchanged).',
  'prefs.language': 'Language',
  'prefs.languageZh': '中文',
  'prefs.languageEn': 'English',
  'prefs.timeZone': 'Display time zone',
  'prefs.restoreAuto': 'Use automatic',
  'prefs.note':
    'Timestamps are shown in the selected time zone (including DST). Business dates (such as metric dates) stay in the source account local date.',
};
