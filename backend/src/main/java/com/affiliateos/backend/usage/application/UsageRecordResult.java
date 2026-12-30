package com.affiliateos.backend.usage.application;

import java.util.UUID;

public record UsageRecordResult(
        UUID usageRecordId,
        boolean created
) {
}
