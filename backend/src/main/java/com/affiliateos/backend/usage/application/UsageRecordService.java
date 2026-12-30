package com.affiliateos.backend.usage.application;

import com.affiliateos.backend.usage.domain.UsageRecord;
import com.affiliateos.backend.usage.domain.UsageSourceType;
import com.affiliateos.backend.usage.infrastructure.UsageRecordRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Internal metering entry point (4.12.5 Phase 1). Records are append-only and
 * idempotent per {@code (workspace_id, metric, idempotency_key)}: a duplicate
 * idempotency key returns the existing record without writing again. Accepts
 * an optional cost (from price versions maintained by 4.8) and triggers soft
 * quota alerts in the same transaction.
 */
@Service
public class UsageRecordService {

    private static final Pattern METRIC_PATTERN =
            Pattern.compile("^[A-Z][A-Z0-9_]{1,79}$");
    private static final Pattern CURRENCY_PATTERN =
            Pattern.compile("^[A-Z]{3}$");
    private static final int MAX_UNIT_LENGTH = 20;
    private static final int MAX_SOURCE_ID_LENGTH = 128;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 200;
    private static final int MAX_DETAILS_BYTES = 8 * 1024;
    private static final int MAX_QUANTITY_SCALE = 6;
    private static final Duration MAX_AGE = Duration.ofDays(90);
    private static final Duration MAX_FUTURE = Duration.ofMinutes(5);

    private final UsageRecordRepository usageRecordRepository;
    private final UsageQuotaAlertService quotaAlertService;
    private final WorkspaceLookup workspaceLookup;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public UsageRecordService(
            UsageRecordRepository usageRecordRepository,
            UsageQuotaAlertService quotaAlertService,
            WorkspaceLookup workspaceLookup,
            JsonMapper jsonMapper,
            Clock clock
    ) {
        this.usageRecordRepository = usageRecordRepository;
        this.quotaAlertService = quotaAlertService;
        this.workspaceLookup = workspaceLookup;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public UsageRecordResult record(UsageRecordCommand command) {
        validate(command);
        Instant now = clock.instant();
        String metric = command.metric().trim();

        UsageRecord existing = usageRecordRepository
                .findByWorkspaceIdAndMetricAndIdempotencyKey(
                        command.workspaceId(),
                        metric,
                        command.idempotencyKey().trim()
                )
                .orElse(null);
        if (existing != null) {
            return new UsageRecordResult(existing.getId(), false);
        }

        UsageRecord usageRecord = usageRecordRepository.saveAndFlush(
                new UsageRecord(
                        command.workspaceId(),
                        metric,
                        command.quantity(),
                        command.unit().trim(),
                        command.occurredAt(),
                        now,
                        command.sourceType(),
                        command.sourceId() == null || command.sourceId().isBlank()
                                ? null
                                : command.sourceId().trim(),
                        command.idempotencyKey().trim(),
                        command.costAmount(),
                        command.costCurrency(),
                        command.modelPricingId(),
                        command.details()
                )
        );

        quotaAlertService.evaluateAfterRecord(
                command.workspaceId(),
                metric,
                command.occurredAt()
        );

        return new UsageRecordResult(usageRecord.getId(), true);
    }

    private void validate(UsageRecordCommand command) {
        if (command == null) {
            throw new UsageValidationException("Usage command is required.");
        }
        if (command.workspaceId() == null
                || !workspaceLookup.isActive(command.workspaceId())) {
            throw new UsageValidationException("Workspace must be ACTIVE.");
        }
        if (command.metric() == null
                || !METRIC_PATTERN.matcher(command.metric().trim()).matches()) {
            throw new UsageValidationException(
                    "metric must be uppercase snake case (2-80 characters)."
            );
        }
        if (command.quantity() == null || command.quantity().signum() < 0) {
            throw new UsageValidationException(
                    "quantity must be a non-negative number."
            );
        }
        if (command.quantity().stripTrailingZeros().scale() > MAX_QUANTITY_SCALE) {
            throw new UsageValidationException(
                    "quantity must not have more than 6 decimal places."
            );
        }
        if (command.unit() == null
                || command.unit().isBlank()
                || command.unit().trim().length() > MAX_UNIT_LENGTH) {
            throw new UsageValidationException(
                    "unit must contain between 1 and 20 characters."
            );
        }
        if (command.occurredAt() == null) {
            throw new UsageValidationException("occurredAt is required.");
        }
        Instant now = clock.instant();
        if (command.occurredAt().isBefore(now.minus(MAX_AGE))) {
            throw new UsageValidationException(
                    "occurredAt must not be older than 90 days."
            );
        }
        if (command.occurredAt().isAfter(now.plus(MAX_FUTURE))) {
            throw new UsageValidationException(
                    "occurredAt must not be more than 5 minutes in the future."
            );
        }
        if (command.sourceType() == null) {
            throw new UsageValidationException("sourceType is required.");
        }
        if (command.sourceId() != null
                && command.sourceId().trim().length() > MAX_SOURCE_ID_LENGTH) {
            throw new UsageValidationException(
                    "sourceId must not exceed 128 characters."
            );
        }
        if (command.idempotencyKey() == null
                || command.idempotencyKey().isBlank()
                || command.idempotencyKey().trim().length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new UsageValidationException(
                    "idempotencyKey must contain between 1 and 200 characters."
            );
        }
        boolean hasCostAmount = command.costAmount() != null;
        boolean hasCostCurrency = command.costCurrency() != null;
        if (hasCostAmount != hasCostCurrency) {
            throw new UsageValidationException(
                    "costAmount and costCurrency must be provided together."
            );
        }
        if (hasCostAmount) {
            if (command.costAmount().signum() < 0) {
                throw new UsageValidationException(
                        "costAmount must be a non-negative number."
                );
            }
            if (command.costAmount().stripTrailingZeros().scale() > MAX_QUANTITY_SCALE) {
                throw new UsageValidationException(
                        "costAmount must not have more than 6 decimal places."
                );
            }
            if (!CURRENCY_PATTERN.matcher(command.costCurrency()).matches()) {
                throw new UsageValidationException(
                        "costCurrency must be a 3-letter uppercase code."
                );
            }
        }
        validateDetails(command.details());
    }

    private void validateDetails(Map<String, Object> details) {
        Map<String, Object> effective = details == null ? Map.of() : details;
        try {
            byte[] bytes = jsonMapper.writeValueAsBytes(effective);
            if (bytes.length > MAX_DETAILS_BYTES) {
                throw new UsageValidationException(
                        "details must not exceed 8 KiB."
                );
            }
        } catch (JacksonException exception) {
            throw new UsageValidationException(
                    "details is not valid JSON."
            );
        }
    }

    static Instant truncateToMicros(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS);
    }
}
