package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.domain.ConversionStatus;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * BonusArrive postback adapter (Phase A). The platform forwards the Google-shaped
 * tracking parameters (subid / sub2id) plus order fields:
 * order_id (alias order/conversion_id), status (pending|approved|rejected|reversed),
 * amount, currency, commission, commission_currency, conversion_time (ISO-8601).
 * Unknown status values are surfaced as null status (IGNORED, never guessed).
 */
@Component
public class BonusArrivePostbackAdapter implements PostbackAdapter {

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");
    private static final List<String> CONVERSION_ID_KEYS = List.of("order_id", "order", "conversion_id");
    private static final List<String> STATUS_KEYS = List.of("status", "conversion_status");
    private static final Set<String> EXTRA_KEYS = Set.of("sub3id", "sub4id", "clickref", "irclickid", "country");

    public Set<String> networkCodes() {
        return Set.of("BONUSARRIVE");
    }

    @Override
    public String trafficSource() {
        return "GOOGLE_ADS";
    }

    @Override
    public String adapterCode() {
        return "bonusarrive";
    }

    @Override
    public String paramsSchemaVersion() {
        return "v1";
    }

    @Override
    public ParsedPostback parse(Map<String, String> params) {
        String conversionId = firstNonBlank(params, CONVERSION_ID_KEYS);
        if (conversionId == null) {
            throw new TrackingValidationException("order_id is required.");
        }
        if (conversionId.length() > 255) {
            throw new TrackingValidationException("order_id is too long.");
        }
        String rawStatus = firstNonBlank(params, STATUS_KEYS);
        if (rawStatus == null) {
            throw new TrackingValidationException("status is required.");
        }
        ConversionStatus status = mapStatus(rawStatus.trim().toLowerCase(Locale.ROOT));

        BigDecimal amount = parseAmount(params.get("amount"), "amount");
        String currency = normalizeCurrency(params.get("currency"), "currency");
        if (amount != null && currency == null) {
            throw new TrackingValidationException("currency is required when amount is present.");
        }
        BigDecimal commission = parseAmount(params.get("commission"), "commission");
        String commissionCurrency = normalizeCurrency(params.get("commission_currency"), "commission_currency");
        if (commissionCurrency == null) {
            commissionCurrency = currency;
        }
        if (commission != null && commissionCurrency == null) {
            throw new TrackingValidationException("commission_currency is required when commission is present.");
        }
        Instant conversionTime = parseInstant(params.get("conversion_time"));

        Map<String, Object> extras = new LinkedHashMap<>();
        for (String key : EXTRA_KEYS) {
            String value = params.get(key);
            if (value != null && !value.isBlank()) {
                extras.put(key, value.trim().length() > 255 ? value.trim().substring(0, 255) : value.trim());
            }
        }
        return new ParsedPostback(
                conversionId.trim(),
                status,
                rawStatus.trim(),
                amount,
                currency,
                commission,
                commissionCurrency,
                conversionTime,
                blankToNull(params.get("subid")),
                blankToNull(params.get("sub2id")),
                extras.isEmpty() ? null : extras);
    }

    private static ConversionStatus mapStatus(String value) {
        return switch (value) {
            case "pending" -> ConversionStatus.PENDING;
            case "approved" -> ConversionStatus.APPROVED;
            case "rejected" -> ConversionStatus.REJECTED;
            case "reversed" -> ConversionStatus.REVERSED;
            default -> null;
        };
    }

    private static String firstNonBlank(Map<String, String> params, List<String> keys) {
        for (String key : keys) {
            String value = params.get(key);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static BigDecimal parseAmount(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.trim());
        } catch (NumberFormatException exception) {
            throw new TrackingValidationException(field + " must be a decimal number.");
        }
        if (value.signum() < 0 || value.scale() > 6 || value.compareTo(MAX_AMOUNT) >= 0) {
            throw new TrackingValidationException(field + " must be non-negative with at most 6 decimals.");
        }
        return value;
    }

    private static String normalizeCurrency(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("^[A-Z]{3}$")) {
            throw new TrackingValidationException(field + " must be an ISO-4217 currency code.");
        }
        return normalized;
    }

    private static Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new TrackingValidationException("conversion_time must be an ISO-8601 instant.");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
