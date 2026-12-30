package com.affiliateos.backend.tracking.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Rematch selector: conversionIds, all=true, or dateFrom/dateTo (received_at UTC days). */
public record RematchRequest(
        List<UUID> conversionIds,
        Boolean all,
        LocalDate dateFrom,
        LocalDate dateTo
) {
}
