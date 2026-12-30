package com.affiliateos.backend.tracking.application;

import java.util.List;
import java.util.UUID;

/** Result of a Google Ads metrics push (200 = processed, possibly with row-level rejections). */
public record MetricsPushResponse(
        UUID batchId,
        int accepted,
        int rejected,
        int upserted,
        boolean replayed,
        List<RowError> errors
) {
    /** Row-level error: 0-based row index (null for batch-level), stable code and field name. */
    public record RowError(Integer row, String code, String field) {
    }
}
