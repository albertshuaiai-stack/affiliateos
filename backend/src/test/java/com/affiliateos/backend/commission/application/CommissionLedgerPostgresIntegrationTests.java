package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.commission.domain.ObservationSourceKind;
import com.affiliateos.backend.commission.domain.ObservationStatus;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 4.7.3a ledger core: observation idempotency, platform entries, projection, rebuild (with V51-V53). */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class CommissionLedgerPostgresIntegrationTests {

    private static final Instant NOW = Instant.now();
    private static final Instant CONVERSION_TIME = NOW.minusSeconds(3600);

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
    private CommissionLedgerService ledgerService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private WorkspaceRepository workspaceRepository;
    @Autowired
    private AffiliateNetworkRepository networkRepository;
    @Autowired
    private NetworkAccountRepository networkAccountRepository;
    @Autowired
    private ProgramRepository programRepository;
    @Autowired
    private OfferRepository offerRepository;
    @Autowired
    private ConversionRepository conversionRepository;

    @Test
    void shouldIngestObservationsAppendEntriesUpdateProjectionAndRebuildIdempotently() {
        Workspace ws = workspaceRepository.saveAndFlush(new Workspace("Ledger", "lg-" + UUID.randomUUID()));
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                ws.getId(), networkId, "Account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                ws.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                ws.getId(), program.getId(), null, "Offer", null, "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&url=", null, List.of("US"), null, "USD", null, null, null));
        Conversion conversion = conversionRepository.saveAndFlush(Conversion.create(
                ws.getId(), account.getId(), "CV-" + UUID.randomUUID(), null, ConversionStatus.PENDING,
                new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", CONVERSION_TIME,
                null, null, false, null, NOW));
        UUID wsId = ws.getId(), convId = conversion.getId();

        var pending = ledgerService.ingestObservation(wsId, command(conversion, offer.getId(), account.getId(),
                ObservationStatus.PENDING, new BigDecimal("9.60"), "USD", null));
        assertFalse(pending.duplicate());
        assertEquals(1, count("SELECT COUNT(*) FROM commission_platform_observations WHERE workspace_id = ?", wsId));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_transactions WHERE conversion_id = ? AND entry_type='PLATFORM_COMMISSION' AND entry_seq=1 AND status='PENDING'", convId));
        assertEquals("PENDING", stringQuery("SELECT status FROM commission_current_state WHERE conversion_id = ?", convId));
        assertEquals(0, new BigDecimal("9.60").compareTo(jdbc.queryForObject(
                "SELECT amount FROM commission_current_state WHERE conversion_id = ?", BigDecimal.class, convId)));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_status_history WHERE conversion_id = ?", convId));

        // identical observation replay (same fingerprint) -> duplicate no-op
        var replay = ledgerService.ingestObservation(wsId, command(conversion, offer.getId(), account.getId(),
                ObservationStatus.PENDING, new BigDecimal("9.60"), "USD", null));
        assertTrue(replay.duplicate());
        assertEquals(1, count("SELECT COUNT(*) FROM commission_platform_observations WHERE workspace_id = ?", wsId));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_transactions WHERE conversion_id = ?", convId));

        // APPROVED -> second entry, projection APPROVED, history grows
        var approved = ledgerService.ingestObservation(wsId, command(conversion, offer.getId(), account.getId(),
                ObservationStatus.APPROVED, new BigDecimal("9.60"), "USD", "evt-2"));
        assertFalse(approved.duplicate());
        assertEquals(2, count("SELECT COUNT(*) FROM commission_transactions WHERE conversion_id = ?", convId));
        assertEquals("APPROVED", stringQuery("SELECT status FROM commission_current_state WHERE conversion_id = ?", convId));
        assertEquals(2, count("SELECT COUNT(*) FROM commission_status_history WHERE conversion_id = ?", convId));

        // REVERSED -> POSTED REVERSAL entry (-9.60) targeting the approved platform entry; projection REVERSED
        var reversed = ledgerService.ingestObservation(wsId, command(conversion, offer.getId(), account.getId(),
                ObservationStatus.REVERSED, new BigDecimal("9.60"), "USD", "evt-3"));
        assertFalse(reversed.duplicate());
        assertEquals("REVERSED", stringQuery("SELECT status FROM commission_current_state WHERE conversion_id = ?", convId));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_transactions WHERE conversion_id = ? AND entry_type='REVERSAL' AND status='POSTED' AND amount = -9.60 AND origin='PLATFORM'", convId));
        assertEquals(0, new BigDecimal("9.60").compareTo(jdbc.queryForObject(
                "SELECT reversed_amount FROM commission_current_state WHERE conversion_id = ?", BigDecimal.class, convId)));
        assertEquals(3, count("SELECT COUNT(*) FROM commission_status_history WHERE conversion_id = ?", convId));

        // rebuild projection replays ledger without touching it
        CommissionLedgerService.RebuildResult rebuild = ledgerService.rebuildProjection(wsId, null, null, null);
        assertEquals(1, rebuild.rebuilt());
        assertEquals(0, rebuild.mismatches());
        assertEquals(3, count("SELECT COUNT(*) FROM commission_transactions WHERE conversion_id = ?", convId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT rebuild_version FROM commission_current_state WHERE conversion_id = ?", Integer.class, convId));
        assertEquals("REVERSED", stringQuery("SELECT status FROM commission_current_state WHERE conversion_id = ?", convId));
    }

    private static CommissionLedgerService.ObservationCommand command(Conversion conversion, UUID offerId,
            UUID accountId, ObservationStatus status, BigDecimal commission, String commissionCurrency,
            String sourceEventId) {
        return new CommissionLedgerService.ObservationCommand(conversion.getId(), offerId, null, accountId,
                status, new BigDecimal("120.00"), "USD", commission, commissionCurrency, CONVERSION_TIME,
                CONVERSION_TIME.atZone(ZoneId.of("UTC")).toLocalDate(), CONVERSION_TIME.atZone(ZoneId.of("UTC")).toLocalDate(),
                ObservationSourceKind.EVENT, sourceEventId, null);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String stringQuery(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }
}
