package com.affiliateos.backend.tracking.web;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

public record ReconciliationRecomputeRequest(
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate dateFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate dateTo
) {
}
