package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.application.YeahpromosFieldMapping.AttributionSlots;
import com.affiliateos.backend.integration.application.YeahpromosFieldMapping.CanonicalCommissionEvent;
import com.affiliateos.backend.integration.domain.SyncRunStatus;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B0 YP adapter skeleton unit tests (no Spring, no HTTP, no database): field mapping, status aliases,
 * tag slots, idempotency key, amount validation and the adapter's local-only config/credential checks.
 * Everything marked provisional (YP status enumeration, Creation Date format, oid vs id) is covered as
 * "does not guess": unknown values stay null and are recorded by the caller, never invented.
 */
class YeahpromosAdapterSkeletonTest {

    private final YeahpromosIntegrationAdapter adapter = new YeahpromosIntegrationAdapter();

    @Test
    void shouldMapYpPostbackFieldsToTheCanonicalCommissionEvent() {
        Map<String, String> postback = Map.of(
                "Advert ID", "900003",
                "Order ID", "YP-OID-0001",
                "ID", "NET-0001",
                "Amount", "120.00",
                "Sale Commission", "9.60",
                "Creation Date", "2027-01-02 10:00:00",
                "Status", "Approved",
                "Tag 1", "555_1016042115",
                "Tag 2", "666_Cj0STGgclid0001",
                "Tag 3", "v1");
        CanonicalCommissionEvent event = YeahpromosFieldMapping.mapPostback(postback, "hash-1");

        assertEquals("yeahpromos", event.platform());
        assertEquals("900003", event.offerExternalId());
        assertEquals("YP-OID-0001", event.transactionId());
        assertEquals("NET-0001", event.externalRef());
        assertEquals(0, new BigDecimal("120.00").compareTo(event.saleAmount()));
        assertEquals("USD", event.saleCurrency());
        assertEquals(0, new BigDecimal("9.60").compareTo(event.commissionAmount()));
        assertEquals("USD", event.commissionCurrency());
        assertEquals("Approved", event.statusRaw());
        assertEquals("APPROVED", event.statusMapped());
        assertEquals("2027-01-02 10:00:00", event.occurredAtRaw());
        assertEquals("555_1016042115", event.tag1());
        assertEquals("666_Cj0STGgclid0001", event.tag2());
        assertEquals("v1", event.tag3());
        assertEquals("POSTBACK", event.sourceKind());
        assertEquals("hash-1", event.payloadHash());
    }

    @Test
    void shouldMapYpTransactionRowAndKeepMissingAmountAsNull() {
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("id", "NET-0002");
        row.put("advert_id", "900004");
        row.put("oid", "YP-OID-0002");
        row.put("creationDate_time", "2027-01-02T11:00:00Z");
        row.put("amount", "90.00");
        row.put("sale_comm", "8.00");
        row.put("status", "pending");
        row.put("tag1", "555_1016042115");
        row.put("tag2", "667_Cj0STGgclid0002");
        row.put("tag3", null);
        CanonicalCommissionEvent event = YeahpromosFieldMapping.mapTransaction(row, "hash-2");

        assertEquals("yeahpromos", event.platform());
        assertEquals("900004", event.offerExternalId());
        assertEquals("YP-OID-0002", event.transactionId());
        assertEquals("NET-0002", event.externalRef());
        assertEquals("PENDING", event.statusMapped());
        assertEquals("API_PULL", event.sourceKind());

        Map<String, Object> missingAmount = new java.util.LinkedHashMap<>(row);
        missingAmount.remove("amount");
        missingAmount.remove("sale_comm");
        missingAmount.put("status", "whatever");
        CanonicalCommissionEvent partial = YeahpromosFieldMapping.mapTransaction(missingAmount, "hash-3");
        assertNull(partial.saleAmount());
        assertNull(partial.commissionAmount());
        assertNull(partial.statusMapped());
        assertEquals("whatever", partial.statusRaw());
    }

    @Test
    void shouldMapProvisionalStatusAliasesAndNeverGuessUnknownValues() {
        assertEquals("PENDING", YeahpromosFieldMapping.mapStatus("Pending"));
        assertEquals("APPROVED", YeahpromosFieldMapping.mapStatus("Payable"));
        assertEquals("APPROVED", YeahpromosFieldMapping.mapStatus(" approved "));
        assertEquals("REJECTED", YeahpromosFieldMapping.mapStatus("Canceled"));
        assertEquals("REVERSED", YeahpromosFieldMapping.mapStatus("reversal"));
        assertNull(YeahpromosFieldMapping.mapStatus("weird-status"));
        assertNull(YeahpromosFieldMapping.mapStatus(" "));
        assertNull(YeahpromosFieldMapping.mapStatus(null));
    }

    @Test
    void shouldParseAttributionSlotsWithClickCampaignAndUnmatchedLevels() {
        AttributionSlots click = YeahpromosFieldMapping.parseTags("555_1016042115", "666_Cj0STGgclid0001");
        assertEquals("555", click.campaignRef());
        assertEquals("1016042115", click.customerId());
        assertEquals("666", click.adgroupId());
        assertEquals("Cj0STGgclid0001", click.gclid());
        assertEquals("CLICK", click.level());

        AttributionSlots campaign = YeahpromosFieldMapping.parseTags("555_1016042115", null);
        assertEquals("CAMPAIGN", campaign.level());
        assertNull(campaign.adgroupId());
        assertNull(campaign.gclid());

        // gclid may contain underscores: tag2 splits on the first underscore only
        AttributionSlots underscore = YeahpromosFieldMapping.parseTags("555_1016042115", "666_gclid_a_b");
        assertEquals("666", underscore.adgroupId());
        assertEquals("gclid_a_b", underscore.gclid());
        assertEquals("CLICK", underscore.level());

        assertEquals("UNMATCHED", YeahpromosFieldMapping.parseTags(null, "666_Cj0").level());
        assertEquals("UNMATCHED", YeahpromosFieldMapping.parseTags("no-underscore", "666_Cj0").level());
        assertEquals("UNMATCHED", YeahpromosFieldMapping.parseTags("_1016042115", null).level());
        assertEquals("UNMATCHED", YeahpromosFieldMapping.parseTags("", "").level());
    }

    @Test
    void shouldBuildTheIdempotencyKeyFromAccountAndOrderIdAndRejectBlankParts() {
        assertEquals("yeahpromos:acct-1:YP-OID-0001",
                YeahpromosFieldMapping.idempotencyKey("acct-1", "YP-OID-0001"));
        assertNotEquals(YeahpromosFieldMapping.idempotencyKey("acct-1", "oid-1"),
                YeahpromosFieldMapping.idempotencyKey("acct-2", "oid-1"));
        assertThrows(IllegalArgumentException.class, () -> YeahpromosFieldMapping.idempotencyKey(null, "oid-1"));
        assertThrows(IllegalArgumentException.class, () -> YeahpromosFieldMapping.idempotencyKey("acct-1", " "));
    }

    @Test
    void shouldValidateAmountsWithoutConvertingOrRounding() {
        assertEquals(0, new BigDecimal("9.60").compareTo(YeahpromosFieldMapping.amount(" 9.60 ")));
        assertNull(YeahpromosFieldMapping.amount(null));
        assertNull(YeahpromosFieldMapping.amount(" "));
        assertThrows(IllegalArgumentException.class, () -> YeahpromosFieldMapping.amount("-1.00"));
        assertThrows(IllegalArgumentException.class, () -> YeahpromosFieldMapping.amount("1.1234567"));
        assertThrows(IllegalArgumentException.class, () -> YeahpromosFieldMapping.amount("abc"));
    }

    @Test
    void shouldExposeYpProviderMetadataAndConstants() {
        assertEquals("yeahpromos", adapter.providerCode());
        assertEquals(java.util.Set.of("yeahpromos.com"), adapter.allowedHosts());
        assertEquals(java.util.Set.of("WEBSITE_TOKEN"), adapter.credentialKinds());
        assertEquals(java.util.Set.of("WEBSITE_TOKEN"), adapter.requiredCredentialKinds());
        assertEquals(10, YeahpromosFieldMapping.RATE_LIMIT_PER_MINUTE);
        assertEquals(1000, YeahpromosFieldMapping.PAGE_LIMIT);
        assertEquals(4, YeahpromosFieldMapping.POSTBACK_CADENCE_HOURS);
        assertEquals("USD", YeahpromosFieldMapping.DEFAULT_CURRENCY);
    }

    @Test
    void shouldValidateConfigAndCredentialSchemaWithoutRepeatingSecrets() {
        adapter.validateConfig(Map.of("siteId", "123456", "defaultCurrency", "USD"));
        adapter.validateConfig(Map.of("siteId", "abc-SITE_1"));
        InvalidIntegrationRequestException missingSite = assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of("defaultCurrency", "USD")));
        assertFalse(missingSite.getMessage().contains("USD"));
        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of("siteId", "123", "unknownKey", "x")));
        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of("siteId", "123", "defaultCurrency", "usd")));

        adapter.validateCredentialPayload("WEBSITE_TOKEN", Map.of("token", "secret-value-1"));
        assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload("WEBSITE_TOKEN", Map.of("token", " ")));
        assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload("WEBSITE_TOKEN", Map.of("token", "x", "extra", "y")));
        InvalidCredentialPayloadException wrongKind = assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload("API_KEY", Map.of("token", "secret-value-1")));
        assertFalse(wrongKind.getMessage().contains("secret-value-1"));
    }

    @Test
    void shouldOnlyValidateLocallyInTheSkeletonTestConnectionAndReportSyncUnsupported() {
        IntegrationContext context = new IntegrationContext(
                UUID.randomUUID(), UUID.randomUUID(), "yeahpromos", null,
                Map.of("siteId", "123456"),
                Map.of("WEBSITE_TOKEN", Map.of("token", "secret-value-1")),
                null);
        ConnectionTestResult ok = adapter.testConnection(context);
        assertTrue(ok.ok());
        assertNull(ok.errorCode());

        IntegrationContext invalid = new IntegrationContext(
                UUID.randomUUID(), UUID.randomUUID(), "yeahpromos", null,
                Map.of(),
                Map.of("WEBSITE_TOKEN", Map.of("token", "secret-value-1")),
                null);
        ConnectionTestResult failed = adapter.testConnection(invalid);
        assertFalse(failed.ok());
        assertEquals("INVALID_CONFIG", failed.errorCode());

        IntegrationSyncRequest request = new IntegrationSyncRequest(
                UUID.randomUUID(), Instant.parse("2026-12-30T00:00:00Z"), Instant.parse("2027-01-02T00:00:00Z"), null);
        SyncResult result = adapter.sync(context, request);
        assertEquals(SyncRunStatus.FAILED, result.status());
        assertEquals("UNSUPPORTED", result.errorCode());
    }
}
