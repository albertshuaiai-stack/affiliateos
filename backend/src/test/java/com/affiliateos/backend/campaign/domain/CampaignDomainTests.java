package com.affiliateos.backend.campaign.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CampaignDomainTests {

    private static final UUID WS = UUID.randomUUID();
    private static final UUID SOURCE = UUID.randomUUID();
    private static final UUID OFFER = UUID.randomUUID();
    private static final UUID CAMPAIGN = UUID.randomUUID();

    private static Campaign campaign() {
        return Campaign.create(WS, SOURCE, OFFER, " Brand US ", "brand-us", " desc ",
                "us", "en-US", new BigDecimal("50"), "usd", TargetType.ROAS, new BigDecimal("1.5"),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"), null, null, null);
    }

    @Test
    void campaignValidatesFieldsAndNormalizes() {
        Campaign campaign = campaign();
        assertEquals("Brand US", campaign.getName());
        assertEquals("brand-us", campaign.getCode());
        assertEquals("US", campaign.getCountry());
        assertEquals("USD", campaign.getBudgetCurrency());
        assertEquals(CampaignStatus.DRAFT, campaign.getStatus());
        assertTrue(campaign.isAutoTagging());
        assertThrows(IllegalArgumentException.class, () -> Campaign.create(WS, SOURCE, OFFER, "n", "Bad Code",
                null, "US", null, null, null, null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Campaign.create(WS, SOURCE, OFFER, "n", "ok",
                null, "USA", null, null, null, null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Campaign.create(WS, SOURCE, OFFER, "n", "ok",
                null, "US", null, null, null, TargetType.NONE, new BigDecimal("1"), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Campaign.create(WS, SOURCE, OFFER, "n", "ok",
                null, "US", null, null, null, TargetType.CPA, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Campaign.create(WS, SOURCE, OFFER, "n", "ok",
                null, "US", null, null, null, null, null, LocalDate.parse("2026-02-01"),
                LocalDate.parse("2026-01-01"), null, null, null));
    }

    @Test
    void campaignStatusMachine() {
        Campaign campaign = campaign();
        assertThrows(IllegalStateException.class, () -> campaign.changeStatus(CampaignStatus.ACTIVE));
        assertThrows(IllegalStateException.class, () -> campaign.changeStatus(CampaignStatus.PAUSED));
        campaign.activateOnLaunchResult();
        assertEquals(CampaignStatus.ACTIVE, campaign.getStatus());
        campaign.activateOnLaunchResult();
        assertEquals(CampaignStatus.ACTIVE, campaign.getStatus());
        campaign.changeStatus(CampaignStatus.PAUSED);
        campaign.changeStatus(CampaignStatus.ACTIVE);
        campaign.changeStatus(CampaignStatus.COMPLETED);
        campaign.changeStatus(CampaignStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> campaign.changeStatus(CampaignStatus.ACTIVE));

        Campaign draft = campaign();
        draft.changeStatus(CampaignStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> draft.changeStatus(CampaignStatus.DRAFT));
        Campaign archived = campaign();
        archived.changeStatus(CampaignStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, archived::activateOnLaunchResult);
        Campaign paused = campaign();
        paused.activateOnLaunchResult();
        paused.changeStatus(CampaignStatus.PAUSED);
        assertThrows(IllegalStateException.class, paused::activateOnLaunchResult);

        Campaign updating = campaign();
        updating.updateDetails("New name", "", new BigDecimal("10"), "eur", TargetType.CPA, new BigDecimal("20"),
                null, null);
        assertEquals("New name", updating.getName());
        assertNull(updating.getDescription());
        assertEquals("EUR", updating.getBudgetCurrency());
        assertEquals(TargetType.CPA, updating.getTargetType());
        updating.updateDetails(null, null, null, null, TargetType.NONE, null, null, null);
        assertEquals(TargetType.NONE, updating.getTargetType());
        assertNull(updating.getTargetValue());
        assertThrows(IllegalArgumentException.class, () -> updating.updateDetails(null, null, null, null,
                TargetType.CPA, null, null, null));
        updating.activateOnLaunchResult();
        updating.changeStatus(CampaignStatus.PAUSED);
        updating.updateDetails("Paused rename", null, null, null, null, null, null, null);
        assertEquals("Paused rename", updating.getName());
        updating.changeStatus(CampaignStatus.COMPLETED);
        assertThrows(IllegalStateException.class,
                () -> updating.updateDetails("Too late", null, null, null, null, null, null, null));
        Campaign archivedEdit = campaign();
        archivedEdit.changeStatus(CampaignStatus.ARCHIVED);
        assertThrows(IllegalStateException.class,
                () -> archivedEdit.updateDetails("No", null, null, null, null, null, null, null));
    }

    @Test
    void adGroupAndAdStateMachines() {
        AdGroup group = AdGroup.create(WS, CAMPAIGN, " Main group ");
        assertEquals("Main group", group.getName());
        group.rename("Renamed");
        assertThrows(IllegalStateException.class, () -> group.changeStatus(AdGroupStatus.ACTIVE));
        assertThrows(IllegalStateException.class, () -> group.changeStatus(AdGroupStatus.PAUSED));
        group.activateOnLaunchResult();
        assertEquals(AdGroupStatus.ACTIVE, group.getStatus());
        group.activateOnLaunchResult();
        group.changeStatus(AdGroupStatus.PAUSED);
        group.changeStatus(AdGroupStatus.ACTIVE);
        group.changeStatus(AdGroupStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> group.changeStatus(AdGroupStatus.ACTIVE));
        AdGroup directArchived = AdGroup.create(WS, CAMPAIGN, "Other");
        directArchived.changeStatus(AdGroupStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> directArchived.changeStatus(AdGroupStatus.ACTIVE));
        assertThrows(IllegalStateException.class, directArchived::activateOnLaunchResult);
        AdGroup pausedGroup = AdGroup.create(WS, CAMPAIGN, "Paused group");
        pausedGroup.activateOnLaunchResult();
        pausedGroup.changeStatus(AdGroupStatus.PAUSED);
        assertThrows(IllegalStateException.class, pausedGroup::activateOnLaunchResult);

        Ad ad = Ad.create(WS, CAMPAIGN, UUID.randomUUID(), "Ad one", null);
        assertEquals(AdStatus.DRAFT, ad.getStatus());
        assertThrows(IllegalStateException.class, () -> ad.changeStatus(AdStatus.ACTIVE));
        ad.activateOnLaunchResult();
        assertEquals(AdStatus.ACTIVE, ad.getStatus());
        ad.activateOnLaunchResult();
        ad.changeStatus(AdStatus.PAUSED);
        ad.changeStatus(AdStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> ad.changeStatus(AdStatus.PAUSED));
        assertThrows(IllegalStateException.class, ad::activateOnLaunchResult);

        CampaignOffer link = CampaignOffer.createPrimary(WS, CAMPAIGN, OFFER, "us");
        assertEquals(CampaignOfferRole.PRIMARY, link.getRole());
        assertEquals("US", link.getCountry());
        link.archive();
        assertEquals(CampaignOfferStatus.ARCHIVED, link.getStatus());
    }

    @Test
    void trafficSourceAccountNormalizesGoogleCustomerIdAndManagesToken() {
        TrafficSourceAccount account = TrafficSourceAccount.create(WS, "GOOGLE_ADS", "123-456-7890",
                " Main account ", "usd", "Asia/Shanghai", "A".repeat(64), null);
        assertEquals("1234567890", account.getExternalAccountId());
        assertEquals("USD", account.getCurrency());
        assertEquals(1, account.getTokenVersion());
        assertTrue(account.isAdsPushEnabled());
        assertEquals(TrafficSourceAccountStatus.ACTIVE, account.getStatus());
        assertThrows(IllegalArgumentException.class, () -> TrafficSourceAccount.create(WS, "GOOGLE_ADS",
                "abc-123", "x", "USD", "UTC", "a".repeat(64), null));
        assertThrows(IllegalArgumentException.class, () -> TrafficSourceAccount.create(WS, "GOOGLE_ADS",
                "1234567890", "x", "US", "UTC", "a".repeat(64), null));
        assertThrows(IllegalArgumentException.class, () -> TrafficSourceAccount.create(WS, "GOOGLE_ADS",
                "1234567890", "x", "USD", "Not/AZone", "a".repeat(64), null));
        assertThrows(IllegalArgumentException.class, () -> TrafficSourceAccount.create(WS, "GOOGLE_ADS",
                "1234567890", "x", "USD", "UTC", "not-a-hash", null));

        account.rotateToken("b".repeat(64));
        assertEquals("b".repeat(64), account.getPushTokenHash());
        assertEquals(2, account.getTokenVersion());
        account.revoke();
        assertEquals(TrafficSourceAccountStatus.REVOKED, account.getStatus());
        assertNull(account.getPushTokenHash());
        assertThrows(IllegalStateException.class, () -> account.rotateToken("c".repeat(64)));

        TrafficSourceAccount bing = TrafficSourceAccount.create(WS, "BING_ADS", "Acc-123", "Bing",
                "USD", "UTC", null, null);
        assertEquals("Acc-123", bing.getExternalAccountId());
        assertNull(bing.getPushTokenHash());
        TrafficSourceAccount blankHash = TrafficSourceAccount.create(WS, "GOOGLE_ADS",
                "1234567890", "x", "USD", "UTC", "   ", null);
        assertNull(blankHash.getPushTokenHash());
    }

    @Test
    void mappingPlacementTrackingLinkAndTagsValidate() {
        CampaignAdMapping campaignLevel = CampaignAdMapping.create(WS, "GOOGLE_ADS", "1234567890", "111",
                "", "", CAMPAIGN, null, null, OFFER, "US");
        assertEquals("", campaignLevel.getExternalAdgroupId());
        assertNull(campaignLevel.getAdgroupId());
        assertEquals(MappingStatus.ACTIVE, campaignLevel.getMappingStatus());
        assertThrows(IllegalArgumentException.class, () -> CampaignAdMapping.create(WS, "GOOGLE_ADS", "1234567890",
                "111", "222", "", CAMPAIGN, null, null, OFFER, "US"));
        assertThrows(IllegalArgumentException.class, () -> CampaignAdMapping.create(WS, "GOOGLE_ADS", "1234567890",
                "111", "", "", CAMPAIGN, UUID.randomUUID(), null, OFFER, "US"));
        CampaignAdMapping groupLevel = CampaignAdMapping.create(WS, "GOOGLE_ADS", "1234567890", "111",
                "222", "", CAMPAIGN, UUID.randomUUID(), null, OFFER, "US");
        groupLevel.applyExternalStatus("paused", Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z"));
        assertEquals("PAUSED", groupLevel.getExternalStatus());
        groupLevel.archive();
        assertEquals(MappingStatus.ARCHIVED, groupLevel.getMappingStatus());

        Placement placement = Placement.create(WS, CAMPAIGN, SOURCE, " Google Search ", PlacementType.SEARCH,
                null, "us");
        assertEquals(PlacementStatus.ACTIVE, placement.getStatus());
        placement.changeStatus(PlacementStatus.PAUSED);
        placement.changeStatus(PlacementStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> placement.changeStatus(PlacementStatus.ACTIVE));

        TrackingLink link = TrackingLink.create(WS, CAMPAIGN, OFFER, null, null,
                "https://brand.example/landing?ref=1", "google", "cpc", "campaign-1", null, null,
                "Ab12Cd34", null);
        assertEquals("Ab12Cd34", link.getShortCode());
        assertEquals(TrackingLinkStatus.ACTIVE, link.getStatus());
        assertThrows(IllegalArgumentException.class, () -> TrackingLink.create(WS, CAMPAIGN, OFFER, null, null,
                "javascript:alert(1)", null, null, null, null, null, "Ab12Cd34", null));
        assertThrows(IllegalArgumentException.class, () -> TrackingLink.create(WS, CAMPAIGN, OFFER, null, null,
                "https://brand.example", null, null, null, null, null, "abc", null));
        assertThrows(IllegalArgumentException.class, () -> TrackingLink.create(WS, CAMPAIGN, OFFER, null, null,
                "https://brand.example", "bad source!", null, null, null, null, "Ab12Cd34", null));
        link.update(null, null, null, null, null, null, TrackingLinkStatus.DISABLED);
        link.update(null, null, null, null, null, null, TrackingLinkStatus.ACTIVE);
        link.update(null, null, null, null, null, null, TrackingLinkStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> link.update(null, null, null, null, null, null,
                TrackingLinkStatus.ACTIVE));

        assertEquals("brand_us", CampaignTag.normalize(" Brand_US "));
        assertThrows(IllegalArgumentException.class, () -> CampaignTag.normalize("bad tag!"));
        assertThrows(IllegalArgumentException.class, () -> CampaignTag.normalize(""));
    }

    @Test
    void launchTaskLeaseFailureRetryDeadAndResult() {
        UUID accountId = UUID.randomUUID();
        LaunchTask task = LaunchTask.create(WS, CAMPAIGN, UUID.randomUUID(), null, "GOOGLE_ADS", accountId,
                LaunchTaskAction.CREATE_CAMPAIGN, Map.of("campaignId", CAMPAIGN.toString()), "c".repeat(64), null);
        assertEquals(LaunchTaskStatus.QUEUED, task.getStatus());
        assertNull(task.getApprovalId());
        assertNull(task.getDecisionId());
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        task.claim("token-1", t0.plusSeconds(60), t0);
        assertEquals(LaunchTaskStatus.CLAIMED, task.getStatus());
        assertEquals(1, task.getAttempt());
        assertEquals(t0, task.getStartedAt());
        assertThrows(IllegalStateException.class, () -> task.claim("token-2", t0.plusSeconds(60), t0.plusSeconds(10)));
        assertThrows(IllegalStateException.class, () -> task.markExecuting("wrong-token"));
        task.markExecuting("token-1");
        assertEquals(LaunchTaskStatus.EXECUTING, task.getStatus());
        assertThrows(IllegalStateException.class, () -> task.markSucceeded("wrong-token", t0.plusSeconds(5)));
        task.markSucceeded("token-1", t0.plusSeconds(5));
        assertEquals(LaunchTaskStatus.SUCCEEDED, task.getStatus());
        assertNotNull(task.getFinishedAt());
        assertThrows(IllegalStateException.class, () -> task.cancel(t0.plusSeconds(6)));

        LaunchTask retry = LaunchTask.create(WS, CAMPAIGN, null, null, "GOOGLE_ADS", accountId,
                LaunchTaskAction.PAUSE, Map.of(), "d".repeat(64), null);
        retry.claim("t1", t0.plusSeconds(60), t0);
        assertThrows(IllegalStateException.class,
                () -> retry.markFailure("wrong", "PROVIDER_ERROR", "PROVIDER_ERROR", "provider 500", true, t0));
        retry.markFailure("t1", "PROVIDER_ERROR", "PROVIDER_ERROR", "provider 500", true, t0.plusSeconds(1));
        assertEquals(LaunchTaskStatus.QUEUED, retry.getStatus());
        assertEquals(1, retry.getAttempt());
        assertNull(retry.getClaimToken());
        // lease expiry allows a new claim with a rotated token
        LaunchTask lease = LaunchTask.create(WS, CAMPAIGN, null, null, "GOOGLE_ADS", accountId,
                LaunchTaskAction.PAUSE, Map.of(), "e".repeat(64), null);
        lease.claim("old", t0.plusSeconds(5), t0);
        assertFalse(lease.isLeaseExpired(t0.plusSeconds(4)));
        assertTrue(lease.isLeaseExpired(t0.plusSeconds(6)));
        lease.claim("new", t0.plusSeconds(65), t0.plusSeconds(6));
        assertEquals(2, lease.getAttempt());
        assertEquals("new", lease.getClaimToken());
        lease.markFailure("new", "PERMANENT_FAILURE", "PERMANENT_FAILURE", "removed", false, t0.plusSeconds(7));
        assertEquals(LaunchTaskStatus.FAILED, lease.getStatus());
        assertNotNull(lease.getFinishedAt());

        LaunchTask exhausted = LaunchTask.create(WS, CAMPAIGN, null, null, "GOOGLE_ADS", accountId,
                LaunchTaskAction.PAUSE, Map.of(), "f".repeat(64), null);
        for (int attempt = 1; attempt <= LaunchTask.MAX_ATTEMPTS; attempt++) {
            exhausted.claim("token-" + attempt, t0.plusSeconds(60), t0);
            exhausted.markFailure("token-" + attempt, "TRANSIENT_FAILURE", "TRANSIENT_FAILURE", "flaky", true, t0);
        }
        assertEquals(LaunchTaskStatus.DEAD, exhausted.getStatus());
        assertEquals(LaunchTask.MAX_ATTEMPTS, exhausted.getAttempt());
        assertNotNull(exhausted.getFinishedAt());

        LaunchTask capped = LaunchTask.create(WS, CAMPAIGN, null, null, "GOOGLE_ADS", accountId,
                LaunchTaskAction.PAUSE, Map.of(), "9".repeat(64), null);
        capped.claim("c1", t0.plusSeconds(60), t0);
        capped.claim("c2", t0.plusSeconds(180), t0.plusSeconds(120));
        capped.claim("c3", t0.plusSeconds(300), t0.plusSeconds(240));
        assertEquals(3, capped.getAttempt());
        assertThrows(IllegalStateException.class,
                () -> capped.claim("c4", t0.plusSeconds(420), t0.plusSeconds(360)));
        assertEquals(3, capped.getAttempt());
        capped.markDeadOnLeaseExpired("TIMEOUT", "TIMEOUT", "lease expired after max attempts", t0.plusSeconds(360));
        assertEquals(LaunchTaskStatus.DEAD, capped.getStatus());
        assertNull(capped.getClaimToken());
        assertThrows(IllegalStateException.class,
                () -> capped.claim("c5", t0.plusSeconds(500), t0.plusSeconds(400)));

        LaunchTask cancellable = LaunchTask.create(WS, CAMPAIGN, null, null, "GOOGLE_ADS", accountId,
                LaunchTaskAction.PAUSE, Map.of(), "0".repeat(64), null);
        cancellable.cancel(t0);
        assertEquals(LaunchTaskStatus.CANCELLED, cancellable.getStatus());
        assertThrows(IllegalStateException.class, () -> cancellable.cancel(t0));
        assertTrue(cancellable.isTerminal());

        LaunchTaskResult result = LaunchTaskResult.create(WS, UUID.randomUUID(), "1234567890", "111",
                List.of(Map.of("adGroupId", "g1", "externalAdGroupId", "222")), List.of(),
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2",
                Map.of("action", "CREATE_CAMPAIGN"), Map.of("ok", true), 200, null, null, null,
                t0, t0.plusSeconds(2));
        assertEquals("111", result.getExternalCampaignId());
        assertEquals(1, result.getExternalAdgroupIds().size());
        assertEquals(200, result.getHttpStatus());
    }
}
