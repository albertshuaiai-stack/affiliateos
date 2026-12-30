package com.affiliateos.backend.analytics.web;

import java.time.LocalDate;

public record RefreshRequest(
        LocalDate windowFrom,
        LocalDate windowTo,
        String sourceScope
) {
}
