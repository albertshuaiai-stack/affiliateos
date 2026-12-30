package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.campaign.api.CampaignMappingLookup;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup;
import com.affiliateos.backend.tracking.domain.AttributionLevel;
import com.affiliateos.backend.tracking.domain.AttributionStatus;
import com.affiliateos.backend.tracking.domain.MatchStatus;
import com.affiliateos.backend.tracking.domain.QualitySeverity;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AttributionResolverTests {

    private static final UUID WS = UUID.randomUUID();
    private static final UUID CAMPAIGN_A = UUID.randomUUID();
    private static final UUID CAMPAIGN_B = UUID.randomUUID();
    private static final UUID ADGROUP_A = UUID.randomUUID();
    private static final UUID ADGROUP_B = UUID.randomUUID();
    private static final UUID OFFER_A = UUID.randomUUID();
    private static final UUID OFFER_B = UUID.randomUUID();

    private static final class StubMappings implements CampaignMappingLookup {
        final Map<String, List<MappingSnapshot>> rows = new HashMap<>();
        final List<String> lookups = new ArrayList<>();

        static String key(String account, String campaign, String adgroup) {
            return account + "|" + campaign + "|" + adgroup;
        }

        void add(String account, String campaign, String adgroup, String ad, UUID campaignId, UUID adgroupId, UUID offerId) {
            rows.computeIfAbsent(key(account, campaign, adgroup), ignored -> new ArrayList<>())
                    .add(new MappingSnapshot(UUID.randomUUID(), WS, "GOOGLE_ADS", account, campaign, adgroup, ad,
                            campaignId, adgroupId, null, offerId, "ACTIVE"));
        }

        @Override
        public List<MappingSnapshot> findMappings(UUID workspaceId, String trafficSource, String externalAccountId,
                                                  String externalCampaignId, String externalAdgroupId) {
            lookups.add(key(externalAccountId, externalCampaignId, externalAdgroupId));
            return rows.getOrDefault(key(externalAccountId, externalCampaignId, externalAdgroupId), List.of());
        }

        @Override
        public boolean existsMappingForOtherAccount(UUID workspaceId, String trafficSource, String externalCampaignId,
                                                    String externalAdgroupId, String externalAccountId) {
            for (Map.Entry<String, List<MappingSnapshot>> entry : rows.entrySet()) {
                if (entry.getKey().endsWith("|" + externalCampaignId + "|" + externalAdgroupId)
                        && !entry.getKey().startsWith(externalAccountId + "|")
                        && !entry.getValue().isEmpty()) {
                    return true;
                }
            }
            return false;
        }
        @Override
        public List<MappingSnapshot> findActiveMappingsForAccount(UUID workspaceId, String trafficSource, String externalAccountId) {
            List<MappingSnapshot> result = new ArrayList<>();
            for (Map.Entry<String, List<MappingSnapshot>> entry : rows.entrySet()) {
                if (entry.getKey().startsWith(externalAccountId + "|")) {
                    result.addAll(entry.getValue());
                }
            }
            return result;
        }
    }

    private static final class StubAccounts implements TrafficSourceAccountLookup {
        final Map<String, AccountSnapshot> accounts = new HashMap<>();

        void add(String customer, String status, String timezone) {
            accounts.put(customer, new AccountSnapshot(UUID.randomUUID(), WS, "GOOGLE_ADS", customer, status,
                    "USD", timezone, true));
        }

        @Override
        public Optional<AccountSnapshot> findByPushTokenHash(String pushTokenHash) {
            return Optional.empty();
        }

        @Override
        public Optional<AccountSnapshot> findAccount(UUID workspaceId, String trafficSource, String externalAccountId) {
            return Optional.ofNullable(accounts.get(externalAccountId));
        }
    }

    private final StubMappings mappings = new StubMappings();
    private final StubAccounts accounts = new StubAccounts();

    private AttributionResolver resolver() {
        return new AttributionResolver(mappings, accounts);
    }

    private void dualAccountFixture() {
        accounts.add("1234567890", "ACTIVE", "Asia/Shanghai");
        accounts.add("9876543210", "ACTIVE", "America/New_York");
        mappings.add("1234567890", "111", "222", "", CAMPAIGN_A, ADGROUP_A, OFFER_A);
        mappings.add("1234567890", "111", "", "", CAMPAIGN_A, null, OFFER_A);
        mappings.add("9876543210", "111", "222", "", CAMPAIGN_B, ADGROUP_B, OFFER_B);
        mappings.add("9876543210", "999", "888", "", CAMPAIGN_B, ADGROUP_B, OFFER_B);
    }

    @Test
    void dualAccountsSameCampaignIdNeverAmbiguousAndNeverCrossAccount() {
        dualAccountFixture();
        var resolutionA = resolver().resolve(WS, "111_1234567890", "222_Cj0_x");
        assertTrue(resolutionA.attributed());
        assertEquals(MatchStatus.MATCHED, resolutionA.matchStatus());
        assertEquals(AttributionLevel.CLICK, resolutionA.level());
        assertEquals(CAMPAIGN_A, resolutionA.campaignId());
        assertEquals(ADGROUP_A, resolutionA.adgroupId());
        assertEquals(OFFER_A, resolutionA.offerId());
        assertEquals("Cj0_x", resolutionA.externalClickId());
        assertEquals("Asia/Shanghai", resolutionA.accountTimezone());
        assertEquals(AttributionStatus.ATTRIBUTED, resolutionA.attributionStatus());

        var resolutionB = resolver().resolve(WS, "111_9876543210", "222_Cj0_x");
        assertEquals(CAMPAIGN_B, resolutionB.campaignId());
        assertEquals(OFFER_B, resolutionB.offerId());
        assertEquals("America/New_York", resolutionB.accountTimezone());

        // unknown customer: no guessing toward A or B
        var unknown = resolver().resolve(WS, "111_5555555555", "222_Cj0_x");
        assertFalse(unknown.attributed());
        assertEquals(MatchStatus.UNMATCHED, unknown.matchStatus());
        assertEquals(AttributionLevel.NONE, unknown.level());
        assertNull(unknown.campaignId());
        assertTrue(hasIssue(unknown, "CUSTOMER_UNKNOWN"));

        // customer A has no campaign 999 while customer B has one: no fallback
        var cross = resolver().resolve(WS, "999_1234567890", "888_Cj0_x");
        assertFalse(cross.attributed());
        assertNull(cross.campaignId());
        assertTrue(hasIssue(cross, "CUSTOMER_NOT_MAPPED"));
    }

    @Test
    void malformedOrOldFormatSubidIsUnmatchedWithParamFormatInvalid() {
        dualAccountFixture();
        for (String subid : new String[]{null, "", "111", "111_", "_1234567890", "111_123_456", "111_abc",
                "111_123"}) {
            var resolution = resolver().resolve(WS, subid, "222_Cj0_x");
            assertFalse(resolution.attributed(), "not attributed for subid=" + subid);
            assertEquals(MatchStatus.UNMATCHED, resolution.matchStatus());
            assertEquals(AttributionLevel.NONE, resolution.level());
            assertNull(resolution.campaignId());
            assertTrue(hasIssue(resolution, "PARAM_FORMAT_INVALID"));
            assertEquals(AttributionStatus.UNMATCHED, resolution.attributionStatus());
        }
        // even with exactly one registered account, old format is never inferred
        var single = resolver().resolve(WS, "111", null);
        assertTrue(hasIssue(single, "PARAM_FORMAT_INVALID"));
    }

    @Test
    void missingOrBrokenSub2idDegradesButStaysAttributed() {
        dualAccountFixture();
        var campaignOnly = resolver().resolve(WS, "111_1234567890", null);
        assertTrue(campaignOnly.attributed());
        assertEquals(AttributionLevel.CAMPAIGN, campaignOnly.level());
        assertEquals(AttributionStatus.PARTIAL, campaignOnly.attributionStatus());
        assertEquals(CAMPAIGN_A, campaignOnly.campaignId());
        assertNull(campaignOnly.adgroupId());
        assertTrue(hasIssue(campaignOnly, "GCLID_MISSING"));

        var badAdgroup = resolver().resolve(WS, "111_1234567890", "abc_Cj0");
        assertEquals(AttributionLevel.CAMPAIGN, badAdgroup.level());
        assertTrue(hasIssue(badAdgroup, "PARAM_FORMAT_INVALID"));
        assertTrue(hasIssue(badAdgroup, "GCLID_MISSING"));

        var badGclid = resolver().resolve(WS, "111_1234567890", "222_Cj0 KCQ!");
        assertTrue(badGclid.attributed());
        assertEquals(AttributionLevel.ADGROUP, badGclid.level());
        assertEquals(AttributionStatus.ATTRIBUTED, badGclid.attributionStatus());
        assertNull(badGclid.externalClickId());
        assertEquals(ADGROUP_A, badGclid.adgroupId());
        assertTrue(hasIssue(badGclid, "GCLID_MISSING"));
        assertTrue(hasIssue(badGclid, "PARAM_FORMAT_INVALID"));
    }

    @Test
    void ambiguousMappingsAreNotAttributed() {
        dualAccountFixture();
        mappings.add("1234567890", "111", "222", "", CAMPAIGN_B, ADGROUP_B, OFFER_B);
        var resolution = resolver().resolve(WS, "111_1234567890", "222_Cj0_x");
        assertEquals(MatchStatus.AMBIGUOUS, resolution.matchStatus());
        assertEquals(AttributionLevel.NONE, resolution.level());
        assertFalse(resolution.attributed());
        assertNull(resolution.campaignId());
        assertEquals(AttributionStatus.AMBIGUOUS, resolution.attributionStatus());
        assertTrue(hasIssue(resolution, "ATTRIBUTION_AMBIGUOUS"));
        assertTrue(resolution.qualityIssues().stream()
                .anyMatch(issue -> issue.severity() == QualitySeverity.ERROR));
    }

    @Test
    void archivedMappingStillResolvesAndDisabledOrMissingAccountIsUnmatched() {
        dualAccountFixture();
        mappings.rows.get(StubMappings.key("1234567890", "111", "222")).get(0);
        // archived mapping: replace the row with mappingStatus ARCHIVED
        var original = mappings.rows.get(StubMappings.key("1234567890", "111", "222")).get(0);
        mappings.rows.get(StubMappings.key("1234567890", "111", "222")).set(0, new CampaignMappingLookup.MappingSnapshot(
                original.mappingId(), WS, "GOOGLE_ADS", original.externalAccountId(), original.externalCampaignId(),
                original.externalAdgroupId(), original.externalAdId(), original.campaignId(), original.adgroupId(),
                null, original.offerId(), "ARCHIVED"));
        var archived = resolver().resolve(WS, "111_1234567890", "222_Cj0_x");
        assertTrue(archived.attributed());
        assertEquals(CAMPAIGN_A, archived.campaignId());

        var missing = resolver().resolve(WS, "777_1234567890", "222_Cj0_x");
        assertFalse(missing.attributed());
        assertTrue(hasIssue(missing, "MAPPING_MISSING"));
        // adgroup-level row does not fall back to campaign-level silently? it does (campaign mapping exists)
        var campaignFallback = resolver().resolve(WS, "111_1234567890", "999_Cj0_x");
        assertTrue(campaignFallback.attributed());
        assertEquals(AttributionLevel.CAMPAIGN, campaignFallback.level());

        accounts.add("4444444444", "REVOKED", "UTC");
        var disabled = resolver().resolve(WS, "111_4444444444", "222_Cj0_x");
        assertFalse(disabled.attributed());
        assertEquals(MatchStatus.UNMATCHED, disabled.matchStatus());
        assertTrue(hasIssue(disabled, "ACCOUNT_DISABLED"));
        assertNull(disabled.accountTimezone());
    }

    private static boolean hasIssue(AttributionResolver.Resolution resolution, String code) {
        return resolution.qualityIssues().stream().anyMatch(issue -> issue.code().equals(code));
    }
}
