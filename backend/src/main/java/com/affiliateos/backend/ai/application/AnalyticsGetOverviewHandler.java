package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentToolValidationException;
import com.affiliateos.backend.analytics.application.AnalyticsReportService;
import com.affiliateos.backend.analytics.application.AnalyticsReportViews;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 4.8.4 handler for analytics.get_overview (READ). Thin adapter over the 4.10
 * application service: the service itself enforces analytics:read for the
 * requesting user inside the run's workspace (RBAC + workspace scoping), and
 * the gateway's permission gate already checked the same permission.
 *
 * Arguments (all optional): dateFrom, dateTo (ISO yyyy-MM-dd, provided together,
 * <= 366 days), currency (ISO-4217). Unknown keys are rejected.
 * ArchUnit R1e allows ai.application -> analytics.application only (never the
 * analytics repositories).
 */
@Component
public class AnalyticsGetOverviewHandler implements ToolHandler {

    private static final Set<String> ALLOWED_KEYS = Set.of("dateFrom", "dateTo", "currency");

    private final AnalyticsReportService reportService;

    public AnalyticsGetOverviewHandler(AnalyticsReportService reportService) {
        this.reportService = reportService;
    }

    @Override
    public String handlerKey() {
        return "analytics.get_overview";
    }

    @Override
    public String requiredPermission() {
        return "analytics:read";
    }

    @Override
    public Map<String, Object> execute(ToolCallContext context, Map<String, Object> arguments) {
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        for (String key : args.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw new AgentToolValidationException("arguments contains an unsupported key: " + key);
            }
        }
        LocalDate dateFrom = optionalDate(args, "dateFrom");
        LocalDate dateTo = optionalDate(args, "dateTo");
        String currency = optionalString(args, "currency");
        if (currency != null && !currency.matches("^[A-Z]{3}$")) {
            throw new AgentToolValidationException("currency must be an ISO-4217 code.");
        }
        AnalyticsReportViews.Overview overview = reportService.overview(
                context.requestedBy(), context.workspaceId(), dateFrom, dateTo, currency);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("overview", overview);
        return result;
    }

    private static LocalDate optionalDate(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new AgentToolValidationException(key + " must be an ISO date string.");
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException exception) {
            throw new AgentToolValidationException(key + " must be an ISO date (yyyy-MM-dd).");
        }
    }

    private static String optionalString(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new AgentToolValidationException(key + " must be a string.");
        }
        return text.trim().isEmpty() ? null : text.trim();
    }
}
