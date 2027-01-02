package com.affiliateos.backend.integration.application;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;

/**
 * Yeahpromos (YP) field mapping for the B0 adapter skeleton
 * (docs: 2027-01-02_B0_Adapter设计细化_v1 §8.3; 小研 postback 字段映射表 v1).
 *
 * <p>Pure functions only: no HTTP, no persistence, no secrets. Field names follow the YP API docs
 * (Monetization getadvert / Transaction getorder / Post Back URL). Values that are still unverified in
 * production (the real postback status enumeration, the Creation Date format, whether {@code oid} or
 * {@code id} is the stable idempotency key) are handled alias-tolerantly and never guessed: an unknown
 * status maps to {@code null} so the caller records IGNORED + alert instead of inventing a state.</p>
 */
public final class YeahpromosFieldMapping {

    public static final String PROVIDER_CODE = "yeahpromos";
    public static final String CREDENTIAL_KIND_WEBSITE_TOKEN = "WEBSITE_TOKEN";
    public static final String ALLOWED_HOST = "yeahpromos.com";
    public static final int RATE_LIMIT_PER_MINUTE = 10;
    public static final int PAGE_LIMIT = 1000;
    public static final int POSTBACK_CADENCE_HOURS = 4;
    public static final String DEFAULT_CURRENCY = "USD";
    /** 4.6 attribution levels proposed by V66 (CLICK / ADGROUP / CAMPAIGN / UNMATCHED). */
    public static final String LEVEL_CLICK = "CLICK";
    public static final String LEVEL_CAMPAIGN = "CAMPAIGN";
    public static final String LEVEL_UNMATCHED = "UNMATCHED";
    public static final String SOURCE_POSTBACK = "POSTBACK";
    public static final String SOURCE_API_PULL = "API_PULL";

    private static final int MAX_AMOUNT_SCALE = 6;

    private YeahpromosFieldMapping() {
    }

    /**
     * Canonical commission event (aligned with 4.7 佣金事件 + 4.6 postback + 小研 mapping table §1):
     * platform / offer / transactionId / amount / currency / commission / status / occurredAt / trackKeys /
     * payloadHash. This class only maps; the write path stays 4.6 conversions then 4.7 recalculation.
     */
    public record CanonicalCommissionEvent(
            String platform,
            String offerExternalId,
            String transactionId,
            String externalRef,
            BigDecimal saleAmount,
            String saleCurrency,
            BigDecimal commissionAmount,
            String commissionCurrency,
            String statusRaw,
            String statusMapped,
            String occurredAtRaw,
            String tag1,
            String tag2,
            String tag3,
            String sourceKind,
            String payloadHash
    ) {
    }

    /**
     * 4.6 attribution slot parse result. {@code level} is what the slots alone allow:
     * CLICK (tag1 = campaignid_customerId and tag2 = adgroupid_gclid), CAMPAIGN (tag1 only), UNMATCHED
     * (anything else). Mapping/account validation happens in 4.6; nothing is guessed here.
     */
    public record AttributionSlots(
            String campaignRef,
            String customerId,
            String adgroupId,
            String gclid,
            String level
    ) {
    }

    /** Postback mapping (YP Post Back URL fields; aliases tolerate the documented names and API names). */
    public static CanonicalCommissionEvent mapPostback(Map<String, String> params, String payloadHash) {
        Map<String, String> values = params == null ? Map.of() : params;
        return new CanonicalCommissionEvent(
                PROVIDER_CODE,
                first(values, "advert_id", "advertid"),
                first(values, "oid", "order_id", "orderid"),
                first(values, "id"),
                amount(first(values, "amount")),
                DEFAULT_CURRENCY,
                amount(first(values, "sale_commission", "sale_comm", "commission")),
                DEFAULT_CURRENCY,
                first(values, "status"),
                mapStatus(first(values, "status")),
                first(values, "creation_date", "creationdate", "creationdate_time"),
                first(values, "tag1", "tag_1"),
                first(values, "tag2", "tag_2"),
                first(values, "tag3", "tag_3"),
                SOURCE_POSTBACK,
                payloadHash);
    }

    /** Transaction API mapping (getorder row: id, advert_id, oid, creationDate_time, amount, sale_comm, status, tag1-3). */
    public static CanonicalCommissionEvent mapTransaction(Map<String, Object> row, String payloadHash) {
        Map<String, Object> values = row == null ? Map.of() : row;
        return new CanonicalCommissionEvent(
                PROVIDER_CODE,
                firstObject(values, "advert_id", "advertid"),
                firstObject(values, "oid", "order_id", "orderid"),
                firstObject(values, "id"),
                amount(firstObject(values, "amount")),
                DEFAULT_CURRENCY,
                amount(firstObject(values, "sale_comm", "sale_commission", "commission")),
                DEFAULT_CURRENCY,
                firstObject(values, "status"),
                mapStatus(firstObject(values, "status")),
                firstObject(values, "creationdate_time", "creation_date", "creationdate"),
                firstObject(values, "tag1", "tag_1"),
                firstObject(values, "tag2", "tag_2"),
                firstObject(values, "tag3", "tag_3"),
                SOURCE_API_PULL,
                payloadHash);
    }

    /**
     * Provisional YP status aliases (the real enumeration has not been observed in a live postback yet;
     * see §8.7 待实测). Unknown values return {@code null} — the caller records IGNORED + alert.
     * "Only forward" state transitions and REJECTED-vs-REVERSED disambiguation stay in 4.6.
     */
    public static String mapStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "pending", "awaiting", "processing" -> "PENDING";
            case "approved", "confirmed", "payable", "paid", "complete", "completed" -> "APPROVED";
            case "rejected", "declined", "cancelled", "canceled" -> "REJECTED";
            case "reversed", "reversal", "clawback", "refunded", "refund" -> "REVERSED";
            default -> null;
        };
    }

    /**
     * Parses YP Tag1 ({@code {campaignid}_<customerId>}) and Tag2 ({@code {adgroupid}_{gclid}}).
     * Tag1 is split on the last underscore (customerId = external_account_id, a literal, never a
     * credential); Tag2 on the first underscore so the gclid may itself contain underscores.
     * Tag3 is reserved and never influences the level.
     */
    public static AttributionSlots parseTags(String tag1, String tag2) {
        String campaignRef = null;
        String customerId = null;
        if (tag1 != null) {
            String trimmed = tag1.trim();
            int cut = trimmed.lastIndexOf('_');
            if (cut > 0 && cut < trimmed.length() - 1) {
                campaignRef = trimmed.substring(0, cut);
                customerId = trimmed.substring(cut + 1);
            }
        }
        String adgroupId = null;
        String gclid = null;
        if (tag2 != null) {
            String trimmed = tag2.trim();
            int cut = trimmed.indexOf('_');
            if (cut > 0 && cut < trimmed.length() - 1) {
                adgroupId = trimmed.substring(0, cut);
                gclid = trimmed.substring(cut + 1);
            }
        }
        String level;
        if (campaignRef != null && adgroupId != null) {
            level = LEVEL_CLICK;
        } else if (campaignRef != null) {
            level = LEVEL_CAMPAIGN;
        } else {
            level = LEVEL_UNMATCHED;
        }
        return new AttributionSlots(campaignRef, customerId, adgroupId, gclid, level);
    }

    /**
     * Idempotency key: platformCode + platform account + platform transaction id. YP: {@code oid} is the
     * proposed default idempotency key while {@code id} (network unique) is kept as externalRef; the final
     * choice is confirmed against the first real postback (§8.7) — this helper takes the already chosen key.
     */
    public static String idempotencyKey(String platformAccountId, String orderId) {
        if (platformAccountId == null || platformAccountId.isBlank()
                || orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("platformAccountId and orderId are required for the idempotency key.");
        }
        return PROVIDER_CODE + ":" + platformAccountId.trim() + ":" + orderId.trim();
    }

    /**
     * Parses and validates an amount exactly as reported (original currency, never converted): non-negative,
     * at most 6 decimals. Blank -> null (amount missing is represented later by the V67 flags, never by 0).
     */
    public static BigDecimal amount(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("amount is not a valid decimal.");
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException("amount must not be negative.");
        }
        if (value.scale() > MAX_AMOUNT_SCALE) {
            throw new IllegalArgumentException("amount must have at most 6 decimal places.");
        }
        return value;
    }

    /** Yp advert id from the postback "Advert ID" / API advert_id (string form, trimmed). */
    public static String offerExternalId(String advertId) {
        return advertId == null || advertId.isBlank() ? null : advertId.trim();
    }

    private static String first(Map<String, String> values, String... candidates) {
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = normalizeKey(entry.getKey());
            for (String candidate : candidates) {
                if (key.equals(normalizeKey(candidate))) {
                    String value = entry.getValue();
                    if (value != null && !value.isBlank()) {
                        return value.trim();
                    }
                }
            }
        }
        return null;
    }

    private static String firstObject(Map<String, Object> values, String... candidates) {
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = normalizeKey(entry.getKey());
            for (String candidate : candidates) {
                if (key.equals(normalizeKey(candidate))) {
                    Object value = entry.getValue();
                    if (value != null) {
                        String text = String.valueOf(value).trim();
                        if (!text.isEmpty()) {
                            return text;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static String normalizeKey(String key) {
        if (key == null) {
            return "";
        }
        StringBuilder normalized = new StringBuilder();
        for (int index = 0; index < key.length(); index++) {
            char current = key.charAt(index);
            if (Character.isLetterOrDigit(current)) {
                normalized.append(Character.toLowerCase(current));
            }
        }
        return normalized.toString();
    }
}
