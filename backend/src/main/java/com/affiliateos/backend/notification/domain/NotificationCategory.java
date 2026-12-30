package com.affiliateos.backend.notification.domain;

/**
 * Notification categories (4.12 design §3.3.2). Defaults: every category is
 * enabled for in-app and email except MARKETING (opt-in required); SECURITY is
 * critical and can never be disabled by user preference.
 */
public enum NotificationCategory {
    ACCOUNT(true, true, false),
    SECURITY(true, true, true),
    WORKSPACE(true, true, false),
    BILLING(true, true, false),
    USAGE(true, true, false),
    AGENT(true, true, false),
    SYSTEM(true, true, false),
    MARKETING(false, false, false);

    private final boolean defaultInAppEnabled;
    private final boolean defaultEmailEnabled;
    private final boolean critical;

    NotificationCategory(
            boolean defaultInAppEnabled,
            boolean defaultEmailEnabled,
            boolean critical
    ) {
        this.defaultInAppEnabled = defaultInAppEnabled;
        this.defaultEmailEnabled = defaultEmailEnabled;
        this.critical = critical;
    }

    public boolean defaultInAppEnabled() {
        return defaultInAppEnabled;
    }

    public boolean defaultEmailEnabled() {
        return defaultEmailEnabled;
    }

    public boolean critical() {
        return critical;
    }
}
