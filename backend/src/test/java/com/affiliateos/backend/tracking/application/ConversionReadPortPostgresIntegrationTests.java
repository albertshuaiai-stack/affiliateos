package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.tracking.domain.AttributionLevel;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.MatchStatus;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class ConversionReadPortPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ConversionReadPort conversionReadPort;

    @Autowired
    private ConversionRepository conversionRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository networkAccountRepository;

    @Test
    void shouldReadSnapshotsWithCampaignLocalDateAndCursorPagination() {
        Instant now = Instant.parse("2026-12-30T02:00:00Z");
        Workspace workspace = workspaceRepository.saveAndFlush(new Workspace("Read port", "rp-" + UUID.randomUUID()));
        Workspace other = workspaceRepository.saveAndFlush(new Workspace("Read port other", "rpo-" + UUID.randomUUID()));
        NetworkAccount account = account(workspace);
        NetworkAccount otherAccount = account(other);

        Conversion first = conversion(workspace, account, "C1", ConversionStatus.APPROVED, "USD", "9.60", false, now);
        first.applyAttribution("GOOGLE_ADS", "1234567890", "111", "222", "", "gclid-1", null, null, null,
                MatchStatus.MATCHED, AttributionLevel.CLICK, 2, "v1", LocalDate.of(2026, 12, 29), now);
        conversionRepository.saveAndFlush(first);
        Conversion second = conversion(workspace, account, "C2", ConversionStatus.PENDING, "USD", "1.00", false, now);
        second.applyAttribution("GOOGLE_ADS", "1234567890", "111", "222", "", "gclid-2", null, null, null,
                MatchStatus.MATCHED, AttributionLevel.CLICK, 1, "v1", LocalDate.of(2026, 12, 29), now);
        conversionRepository.saveAndFlush(second);
        Conversion third = conversion(workspace, account, "C3", ConversionStatus.REVERSED, "EUR", "2.00", true, now);
        third.applyAttribution("GOOGLE_ADS", "1234567890", "111", "222", "", "gclid-3", null, null, null,
                MatchStatus.MATCHED, AttributionLevel.ADGROUP, 1, "v1", LocalDate.of(2026, 12, 30), now);
        conversionRepository.saveAndFlush(third);
        // unmatched -> campaign_local_date null (excluded from date lists)
        Conversion unmatched = conversion(workspace, account, "C4", ConversionStatus.PENDING, "USD", "0.50", false, now);
        conversionRepository.saveAndFlush(unmatched);
        Conversion otherWorkspaceConversion = conversion(other, otherAccount, "C5", ConversionStatus.APPROVED, "USD",
                "3.00", false, now);
        otherWorkspaceConversion.applyAttribution("GOOGLE_ADS", "1234567890", "111", "222", "", "gclid-5", null, null,
                null, MatchStatus.MATCHED, AttributionLevel.CLICK, 1, "v1", LocalDate.of(2026, 12, 29), now);
        conversionRepository.saveAndFlush(otherWorkspaceConversion);

        var snapshot = conversionReadPort.findById(workspace.getId(), first.getId()).orElseThrow();
        assertEquals(workspace.getId(), snapshot.workspaceId());
        assertEquals(first.getId(), snapshot.conversionId());
        assertEquals(account.getId(), snapshot.networkAccountId());
        assertNull(snapshot.offerId());
        assertNull(snapshot.campaignId());
        assertNull(snapshot.adgroupId());
        assertEquals("APPROVED", snapshot.status());
        assertEquals(LocalDate.of(2026, 12, 29), snapshot.campaignLocalDate());
        assertEquals(0, new BigDecimal("9.60").compareTo(snapshot.commissionAmount()));
        assertEquals("USD", snapshot.commissionCurrency());
        assertEquals(2, snapshot.attributionVersion());
        assertEquals("v1", snapshot.attributionModelVersion());
        assertEquals("MATCHED", snapshot.matchStatus());
        assertEquals("CLICK", snapshot.attributionLevel());
        assertEquals("1234567890", snapshot.externalAccountId());
        assertEquals("111", snapshot.externalCampaignId());
        assertEquals("222", snapshot.externalAdgroupId());
        assertFalse(snapshot.isTest());
        assertNotNull(snapshot.receivedAt());
        assertTrue(conversionReadPort.findById(other.getId(), first.getId()).isEmpty());
        assertTrue(conversionReadPort.findById(workspace.getId(), unmatched.getId()).orElseThrow().campaignLocalDate() == null);

        // page 1 (limit 2) -> 2 items, hasMore, cursor; page 2 -> remaining 1
        var page1 = conversionReadPort.listByCampaignLocalDate(workspace.getId(), LocalDate.of(2026, 12, 29),
                LocalDate.of(2026, 12, 30), null, 2);
        assertEquals(2, page1.items().size());
        assertTrue(page1.hasMore());
        assertNotNull(page1.nextCursor());
        var page2 = conversionReadPort.listByCampaignLocalDate(workspace.getId(), LocalDate.of(2026, 12, 29),
                LocalDate.of(2026, 12, 30), page1.nextCursor(), 2);
        assertEquals(1, page2.items().size());
        assertFalse(page2.hasMore());
        assertNull(page2.nextCursor());
        assertEquals(third.getId(), page2.items().get(0).conversionId());
        assertEquals(3, page1.items().size() + page2.items().size());
        // ordering: (campaignLocalDate, id) ascending
        // PostgreSQL uuid ordering is unsigned byte order (same as lexicographic hex), not Java signed UUID.compareTo
        assertTrue(page1.items().get(0).conversionId().toString()
                .compareTo(page1.items().get(1).conversionId().toString()) <= 0);
        assertEquals(LocalDate.of(2026, 12, 29), page1.items().get(0).campaignLocalDate());
        assertFalse(page1.items().stream().anyMatch(item -> item.conversionId().equals(unmatched.getId())));
        assertFalse(page1.items().stream().anyMatch(item -> item.conversionId().equals(otherWorkspaceConversion.getId())));
        // metric-date list is synonymous
        assertEquals(page1.items().size(), conversionReadPort.listByMetricDate(workspace.getId(),
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 30), null, 2).items().size());
        // single date filter and clamp/invalid inputs
        assertEquals(1, conversionReadPort.listByCampaignLocalDate(workspace.getId(), LocalDate.of(2026, 12, 30),
                LocalDate.of(2026, 12, 30), null, 0).items().size());
        assertThrows(IllegalArgumentException.class, () -> conversionReadPort.listByCampaignLocalDate(workspace.getId(),
                LocalDate.of(2026, 12, 30), LocalDate.of(2026, 12, 29), null, 5));
        assertThrows(IllegalArgumentException.class, () -> conversionReadPort.listByCampaignLocalDate(workspace.getId(),
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 30), "not-a-cursor", 5));
    }

    private NetworkAccount account(Workspace workspace) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        return networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Network account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
    }

    private Conversion conversion(Workspace workspace, NetworkAccount account, String externalId, ConversionStatus status,
                                  String currency, String commission, boolean isTest, Instant now) {
        return conversionRepository.saveAndFlush(Conversion.create(
                workspace.getId(), account.getId(), externalId, null, status,
                new BigDecimal("120.00"), currency, new BigDecimal(commission), currency, now, null, null, isTest,
                null, now));
    }
}
