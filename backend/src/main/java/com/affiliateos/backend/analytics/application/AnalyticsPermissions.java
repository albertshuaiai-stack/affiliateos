package com.affiliateos.backend.analytics.application;

/**
 * 4.10 permission codes (design §6.1 / X-03): all three are seeded for
 * OWNER and ADMIN only; MEMBER receives none (financial-sensitive reads).
 */
public final class AnalyticsPermissions {

    public static final String READ = "analytics:read";
    public static final String EXPORT = "analytics:export";
    public static final String MANAGE = "analytics:manage";

    private AnalyticsPermissions() {
    }
}
