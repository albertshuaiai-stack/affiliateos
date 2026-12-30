package com.affiliateos.backend.notification.application;

/**
 * Effective preference of one category: {@code source} is WORKSPACE, GLOBAL or
 * DEFAULT; critical categories are always reported as enabled.
 */
public record PreferenceView(
        String category,
        boolean emailEnabled,
        boolean inAppEnabled,
        String source,
        boolean critical
) {
}
