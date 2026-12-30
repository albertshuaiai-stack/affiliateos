package com.affiliateos.backend.affiliate.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AffiliateDomainTests {

    private static final UUID WS = UUID.randomUUID();
    private static final UUID NET = UUID.randomUUID();
    private static final UUID OFFER = UUID.randomUUID();
    private static final UUID RULE = UUID.randomUUID();

    @Test
    void affiliateNetworkFactoryValidatesAndNormalizes() {
        AffiliateNetwork network = AffiliateNetwork.create(" BonusArrive ", " BonusArrive ", "https://www.bonusarrive.com", "usd");
        assertEquals("bonusarrive", network.getCode());
        assertEquals("BonusArrive", network.getName());
        assertEquals("USD", network.getDefaultCurrency());
        assertEquals(AffiliateNetworkStatus.ACTIVE, network.getStatus());

        assertThrows(IllegalArgumentException.class, () -> AffiliateNetwork.create("bad code", "X", null, null));
        assertThrows(IllegalArgumentException.class, () -> AffiliateNetwork.create("ok", " ", null, null));
        assertThrows(IllegalArgumentException.class, () -> AffiliateNetwork.create("ok", "X", "javascript:alert(1)", null));
        assertThrows(IllegalArgumentException.class, () -> AffiliateNetwork.create("ok", "X", null, "us"));
        assertNull(AffiliateNetwork.create("ok", "X", "  ", " ").getWebsiteUrl());
    }

    @Test
    void networkAccountFactoryAppliesDefaults() {
        NetworkAccount account = NetworkAccount.create(WS, NET, " Main account ", " ext-4216 ", "bonusarrive", "v1", null);
        assertEquals("Main account", account.getLabel());
        assertEquals("ext-4216", account.getExternalAccountId());
        assertEquals(NetworkAccountStatus.ACTIVE, account.getStatus());
        assertEquals(NetworkAccountSyncStatus.NEVER_SYNCED, account.getSyncStatus());
        assertEquals("bonusarrive", account.getAdapterCode());
        assertEquals("v1", account.getAdapterVersion());
        assertNull(account.getLastCursor());
        assertThrows(IllegalArgumentException.class, () -> NetworkAccount.create(WS, NET, " ", null, null, null, null));
        assertThrows(NullPointerException.class, () -> NetworkAccount.create(null, NET, "L", null, null, null, null));
    }

    @Test
    void credentialFactoryValidatesAndRotatesVersion() {
        byte[] cipher = new byte[]{1, 2, 3};
        byte[] nonce = new byte[12];
        NetworkAccountCredential credential = NetworkAccountCredential.create(UUID.randomUUID(), cipher, nonce, " k1 ", 2, null);
        assertEquals(1, credential.getCredentialVersion());
        assertEquals(2, credential.getCredentialSchemaVersion());
        assertEquals("k1", credential.getKeyVersion());
        assertArrayEquals(cipher, credential.getPayloadCiphertext());

        credential.replacePayload(new byte[]{9}, nonce, "k2", 3, UUID.randomUUID());
        assertEquals(2, credential.getCredentialVersion());
        assertEquals(3, credential.getCredentialSchemaVersion());
        assertEquals("k2", credential.getKeyVersion());

        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccountCredential.create(UUID.randomUUID(), cipher, new byte[11], "k1", 1, null));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccountCredential.create(UUID.randomUUID(), new byte[0], nonce, "k1", 1, null));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccountCredential.create(UUID.randomUUID(), cipher, nonce, " ", 1, null));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccountCredential.create(UUID.randomUUID(), cipher, nonce, "k1", 0, null));
    }

    @Test
    void programFactoryAppliesDefaults() {
        Program program = Program.create(WS, NET, " ext-1 ", " Brand ", " Advertiser ", "https://brand.example", null, null, null);
        assertEquals("ext-1", program.getExternalProgramId());
        assertEquals("Brand", program.getName());
        assertEquals("Advertiser", program.getAdvertiserName());
        assertTrue(program.getPlatformPayload().isEmpty());
        assertEquals("1", program.getPlatformSchemaVersion());
        assertEquals(ProgramStatus.ACTIVE, program.getStatus());
        assertEquals(AffiliateSourceType.MANUAL, program.getSource());

        Program withPayload = Program.create(WS, NET, null, "Brand", null, null, Map.of("category", "retail"), "2", null);
        assertEquals(Map.of("category", "retail"), withPayload.getPlatformPayload());
        assertEquals("2", withPayload.getPlatformSchemaVersion());
        assertThrows(IllegalArgumentException.class, () -> Program.create(WS, NET, null, " ", null, null, null, null, null));
    }

    @Test
    void offerFactoryDefaultsAndValidates() {
        Offer offer = Offer.create(
                WS, UUID.randomUUID(), " ad-1 ", " Offer ", "desc",
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2",
                null, List.of("us", "CA"), "retail", "usd", null, null, null
        );
        assertEquals("ad-1", offer.getExternalOfferId());
        assertEquals("USD", offer.getCurrency());
        assertEquals(List.of("US", "CA"), offer.getCountries());
        assertTrue(offer.getPlatformPayload().isEmpty());
        assertEquals(OfferStatus.ACTIVE, offer.getStatus());
        assertEquals(AffiliateSourceType.MANUAL, offer.getSource());
        assertNull(offer.getTermsUrl());

        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "javascript:alert(1)", "https://b.example", null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null, List.of("USA"), null, null, null, null, null));
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            tooMany.add("" + (char) ('A' + i / 26) + (char) ('A' + i % 26));
        }
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null, tooMany, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null, null, null, "usd1", null, null, null));
    }

    @Test
    void commissionRuleFactoryValidatesRateByType() {
        CommissionRule percentage = CommissionRule.create(WS, OFFER, CommissionRuleType.PERCENTAGE,
                new BigDecimal("12.5"), "usd", LocalDate.of(2026, 1, 1), null, null, null, null, null);
        assertEquals(1, percentage.getVersion());
        assertEquals("USD", percentage.getCurrency());
        assertEquals(CommissionRuleStatus.ACTIVE, percentage.getStatus());
        assertEquals(AffiliateSourceType.MANUAL, percentage.getSource());

        CommissionRule fixed = CommissionRule.create(WS, OFFER, CommissionRuleType.FIXED_AMOUNT,
                new BigDecimal("5.50"), "USD", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28), null, null, null, null);
        assertEquals(0, fixed.getRate().compareTo(new BigDecimal("5.50")));

        CommissionRule tiered = CommissionRule.create(WS, OFFER, CommissionRuleType.TIERED_PERCENTAGE,
                null, "USD", LocalDate.of(2026, 3, 1), null, null, null, null, null);
        assertNull(tiered.getRate());

        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.PERCENTAGE,
                null, "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.PERCENTAGE,
                new BigDecimal("100.000001"), "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.PERCENTAGE,
                new BigDecimal("100.5"), "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.FIXED_AMOUNT,
                null, "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.TIERED_PERCENTAGE,
                new BigDecimal("5"), "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.FIXED_AMOUNT,
                new BigDecimal("5"), "USD", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 31), null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER, CommissionRuleType.FIXED_AMOUNT,
                new BigDecimal("5"), "usd!", LocalDate.of(2026, 1, 1), null, null, null, null, null));
    }

    @Test
    void commissionRuleTierFactoryValidates() {
        CommissionRuleTier tier = CommissionRuleTier.create(WS, RULE, 0, new BigDecimal("0"), new BigDecimal("100"), new BigDecimal("5"));
        assertEquals(0, tier.getTierOrder());
        assertNotNull(tier.getToAmount());
        assertNull(CommissionRuleTier.create(WS, RULE, 1, new BigDecimal("100"), null, new BigDecimal("10")).getToAmount());

        assertThrows(IllegalArgumentException.class,
                () -> CommissionRuleTier.create(WS, RULE, -1, BigDecimal.ZERO, null, new BigDecimal("5")));
        assertThrows(IllegalArgumentException.class,
                () -> CommissionRuleTier.create(WS, RULE, 0, new BigDecimal("-1"), null, new BigDecimal("5")));
        assertThrows(IllegalArgumentException.class,
                () -> CommissionRuleTier.create(WS, RULE, 0, new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("5")));
        assertThrows(IllegalArgumentException.class,
                () -> CommissionRuleTier.create(WS, RULE, 0, BigDecimal.ZERO, BigDecimal.ONE, new BigDecimal("100.5")));
        assertThrows(IllegalArgumentException.class,
                () -> CommissionRuleTier.create(WS, RULE, 0, BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.ZERO));
    }

    @Test
    void credentialReplacePayloadValidatesSchemaVersionAndKeyVersion() {
        byte[] cipher = new byte[]{1, 2, 3};
        byte[] nonce = new byte[12];
        NetworkAccountCredential credential =
                NetworkAccountCredential.create(UUID.randomUUID(), cipher, nonce, " k1 ", 1, null);

        assertThrows(IllegalArgumentException.class,
                () -> credential.replacePayload(cipher, nonce, "k2", 0, null));
        String tooLongKeyVersion = "k".repeat(51);
        assertThrows(IllegalArgumentException.class,
                () -> credential.replacePayload(cipher, nonce, tooLongKeyVersion, 2, null));
        assertThrows(IllegalArgumentException.class,
                () -> credential.replacePayload(cipher, nonce, " ", 2, null));
        assertEquals(1, credential.getCredentialVersion());
    }

    @Test
    void adapterCodeAndVersionLengthsAreValidated() {
        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccount.create(WS, NET, "L", null, "c".repeat(61), "v1", null));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccount.create(WS, NET, "L", null, "bonusarrive", "v".repeat(21), null));
        NetworkAccount account = NetworkAccount.create(WS, NET, "L", null, "bonusarrive", "v1", null);
        account.changeLabel("  New label  ");
        assertEquals("New label", account.getLabel());
        account.changeExternalAccountId("  ext-9 ");
        assertEquals("ext-9", account.getExternalAccountId());
        account.changeExternalAccountId("   ");
        assertNull(account.getExternalAccountId());
        account.changeStatus(NetworkAccountStatus.DISABLED);
        assertEquals(NetworkAccountStatus.DISABLED, account.getStatus());
        assertThrows(IllegalArgumentException.class, () -> account.changeLabel("  "));
    }

    @Test
    void offerCountriesAreNormalizedAndDeduplicated() {
        Offer offer = Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null,
                List.of("us", "US", "ca", "CA"), null, null, null, null, null
        );
        assertEquals(List.of("US", "CA"), offer.getCountries());
    }

    @Test
    void commissionRuleUpdateBumpsVersionAndArchiveIsTerminal() {
        CommissionRule rule = CommissionRule.create(WS, OFFER, CommissionRuleType.FIXED_AMOUNT,
                new BigDecimal("5.50"), "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null);
        assertEquals(1, rule.getVersion());

        rule.updateDefinition(CommissionRuleType.PERCENTAGE, new BigDecimal("8.25"), "eur",
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 31), "ext-9", Map.of("k", "v"), "2");
        assertEquals(2, rule.getVersion());
        assertEquals(CommissionRuleType.PERCENTAGE, rule.getRuleType());
        assertEquals("EUR", rule.getCurrency());
        assertEquals(0, rule.getRate().compareTo(new BigDecimal("8.25")));
        assertEquals("ext-9", rule.getExternalRuleId());

        rule.archive();
        assertEquals(CommissionRuleStatus.ARCHIVED, rule.getStatus());
        assertEquals(2, rule.getVersion());
        assertThrows(IllegalStateException.class, rule::archive);

        assertThrows(IllegalArgumentException.class, () -> CommissionRule.create(WS, OFFER,
                CommissionRuleType.FIXED_AMOUNT, new BigDecimal("1000"), "USD",
                LocalDate.of(2026, 1, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> rule.updateDefinition(
                CommissionRuleType.PERCENTAGE, new BigDecimal("0"), "USD",
                LocalDate.of(2026, 1, 1), null, null, null, null));
    }

    @Test
    void programValidatesUrlsAndStatusTransitions() {
        Program program = Program.create(WS, NET, " ext-1 ", " Brand ", " Advertiser ",
                "https://brand.example", null, null, null);
        assertEquals("https://brand.example", program.getProgramUrl());
        assertThrows(IllegalArgumentException.class, () -> Program.create(WS, NET, null, "Brand",
                null, "javascript:alert(1)", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Program.create(WS, NET, null, "Brand",
                "a".repeat(201), null, null, null, null));

        program.updateDetails(" Updated ", " Advertiser 2 ", "https://updated.example");
        assertEquals("Updated", program.getName());
        assertEquals("Advertiser 2", program.getAdvertiserName());
        assertEquals("https://updated.example", program.getProgramUrl());

        program.changeStatus(ProgramStatus.PAUSED);
        program.changeStatus(ProgramStatus.ACTIVE);
        program.changeStatus(ProgramStatus.ENDED);
        program.changeStatus(ProgramStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> program.changeStatus(ProgramStatus.ACTIVE));

        Program ended = Program.create(WS, NET, null, "Ended", null, null, null, null, null);
        ended.changeStatus(ProgramStatus.ENDED);
        assertThrows(IllegalStateException.class, () -> ended.changeStatus(ProgramStatus.PAUSED));
    }

    @Test
    void offerRejectsClickIdentifiersAndSubidParametersInUrls() {
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example/#gclid=abc", "https://b.example", null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example/?irclickid=1", "https://b.example", null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example/?subid=1", null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example/?sub2id=1", null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example/?subid={campaignid}", null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> Offer.create(
                WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", "javascript:alert(1)", null, null, null, null, null, null));

        Offer ok = Offer.create(WS, UUID.randomUUID(), null, "Offer", null,
                "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null, null, null, null, null, null, null);
        assertEquals("https://www.bonusarrive.com/link?ad=1&c=2&url=", ok.getTrackingUrl());
    }

    @Test
    void offerChangeMethodsValidateAndEnforceTransitions() {
        Offer offer = Offer.create(WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null, List.of("US"), null, "usd", null, null, null);

        offer.changeExternalOfferId(" ext-9 ");
        assertEquals("ext-9", offer.getExternalOfferId());
        offer.changeName(" New name ");
        assertEquals("New name", offer.getName());
        offer.changeDescription(" desc ");
        assertEquals("desc", offer.getDescription());
        offer.changeLandingUrl("https://a.example/new");
        assertEquals("https://a.example/new", offer.getLandingUrl());
        offer.changeTrackingUrl("https://b.example/new?x=1");
        assertEquals("https://b.example/new?x=1", offer.getTrackingUrl());
        offer.changeTermsUrl("https://terms.example");
        assertEquals("https://terms.example", offer.getTermsUrl());
        offer.changeCountries(List.of("us", "US", "ca"));
        assertEquals(List.of("US", "CA"), offer.getCountries());
        offer.changeCategory(" retail ");
        assertEquals("retail", offer.getCategory());
        offer.changeCurrency("eur");
        assertEquals("EUR", offer.getCurrency());

        offer.changeStatus(OfferStatus.PAUSED);
        offer.changeStatus(OfferStatus.ACTIVE);
        offer.changeStatus(OfferStatus.EXPIRED);
        offer.changeStatus(OfferStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> offer.changeStatus(OfferStatus.PAUSED));

        Offer expired = Offer.create(WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null, null, null, null, null, null, null);
        expired.changeStatus(OfferStatus.EXPIRED);
        assertThrows(IllegalStateException.class, () -> expired.changeStatus(OfferStatus.ACTIVE));
        Offer archived = Offer.create(WS, UUID.randomUUID(), null, "Offer", null,
                "https://a.example", "https://b.example", null, null, null, null, null, null, null);
        archived.changeStatus(OfferStatus.ARCHIVED);
        assertThrows(IllegalStateException.class, () -> archived.changeStatus(OfferStatus.PAUSED));
        assertThrows(IllegalStateException.class, () -> archived.changeStatus(OfferStatus.ACTIVE));
    }
}
