package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.infrastructure.ModelUsageRecordRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 4.8 usage summary (GET /agent-usage, ai:read): tokens and cost grouped by
 * provider/model/currency over occurred_at in [from, to). Defaults to the last
 * 30 days; range must not exceed 366 days (design §4.3).
 */
@Service
public class AgentUsageService {

    private static final int DEFAULT_DAYS = 30;
    private static final int MAX_DAYS = 366;

    private final WorkspaceAuthorizationService authorizationService;
    private final ModelUsageRecordRepository usageRepository;

    public AgentUsageService(
            WorkspaceAuthorizationService authorizationService,
            ModelUsageRecordRepository usageRepository
    ) {
        this.authorizationService = authorizationService;
        this.usageRepository = usageRepository;
    }

    @Transactional(readOnly = true)
    public AiViews.UsageReport getUsage(
            UUID workspaceId, UUID actorUserId, Instant from, Instant to) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(Duration.ofDays(DEFAULT_DAYS)) : from;
        if (!start.isBefore(end)) {
            throw new AgentValidationException("dateFrom must be before dateTo.");
        }
        if (Duration.between(start, end).compareTo(Duration.ofDays(MAX_DAYS + 1)) > 0) {
            throw new AgentValidationException("The usage window must not exceed 366 days.");
        }
        List<AiViews.UsageItem> items = new ArrayList<>();
        for (Object[] row : usageRepository.summarize(workspaceId, start, end)) {
            items.add(new AiViews.UsageItem(
                    (String) row[0],
                    (String) row[1],
                    (String) row[2],
                    toLong(row[3]),
                    toLong(row[4]),
                    toLong(row[5]),
                    toLong(row[6]),
                    toLong(row[7]),
                    toBigDecimal(row[8]),
                    toLong(row[9])));
        }
        return new AiViews.UsageReport(start, end, items);
    }

    private static long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Unexpected aggregate type: " + value.getClass().getName());
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        throw new IllegalStateException("Unexpected aggregate type: " + value.getClass().getName());
    }
}
