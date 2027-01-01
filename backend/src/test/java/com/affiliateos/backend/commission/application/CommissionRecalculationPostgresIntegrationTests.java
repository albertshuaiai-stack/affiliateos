package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleType;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.CommissionRuleRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.commission.application.CommissionViews.RecalculationResult;
import com.affiliateos.backend.commission.domain.ObservationSourceKind;
import com.affiliateos.backend.commission.domain.ObservationStatus;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 4.7.4 recalculation: conversion sweep (4.6 read-only), rule selection by historical effective
 * window (all statuses/versions), PERCENTAGE/FIXED estimates, TIERED skip, base-null skip,
 * ledger backfill from platform facts, idempotency, no silent rule gaps.
 */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class CommissionRecalculationPostgresIntegrationTests {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 15);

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

    @Autowired private CommissionRecalculationService recalculationService;
    @Autowired private CommissionLedgerService ledgerService;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private AffiliateNetworkRepository networkRepository;
    @Autowired private NetworkAccountRepository networkAccountRepository;
    @Autowired private ProgramRepository programRepository;
    @Autowired private OfferRepository offerRepository;
    @Autowired private CommissionRuleRepository ruleRepository;
    @Autowired private ConversionRepository conversionRepository;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private WorkspaceMembershipRepository membershipRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void shouldScanConversionsComputeEstimatesAndBackfillLedgerIdempotently() {
        Workspace ws = workspaceRepository.saveAndFlush(new Workspace("Recalc", "rc-" + UUID.randomUUID()));
        UserAccount owner = createActiveUser("recalc-owner");
        createMembership(owner, ws, "OWNER");
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                ws.getId(), networkId, "Account " + UUID.randomUUID(),
                "pub-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));

        UUID offerA = offer(ws, account, "A");
        UUID offerB = offer(ws, account, "B");
        UUID offerC = offer(ws, account, "C");
        UUID offerD = offer(ws, account, "D");
        UUID offerE = offer(ws, account, "E");
        UUID offerF = offer(ws, account, "F");

        rule(ws, offerA, CommissionRuleType.PERCENTAGE, new BigDecimal("10.00"), LocalDate.of(2027, 1, 1), null);
        rule(ws, offerB, CommissionRuleType.PERCENTAGE, new BigDecimal("10.00"), LocalDate.of(2027, 1, 1), null);
        rule(ws, offerB, CommissionRuleType.FIXED_AMOUNT, new BigDecimal("5.00"), LocalDate.of(2027, 1, 1), null);
        rule(ws, offerD, CommissionRuleType.TIERED_PERCENTAGE, null, LocalDate.of(2027, 1, 1), null);
        rule(ws, offerE, CommissionRuleType.FIXED_AMOUNT, new BigDecimal("3.50"), LocalDate.of(2027, 1, 1), null);
        // historical-only rule: covers 2026, NOT the conversion date -> must not be treated as applicable
        rule(ws, offerF, CommissionRuleType.PERCENTAGE, new BigDecimal("12.00"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

        UUID convA = conversion(ws, account, offerA, new BigDecimal("100.00"), null, false);
        UUID convANoBase = conversion(ws, account, offerA, null, null, false);
        UUID convAPlatform = conversion(ws, account, offerA, new BigDecimal("50.00"), new BigDecimal("9.60"), false);
        UUID convB = conversion(ws, account, offerB, new BigDecimal("100.00"), null, false);
        UUID convC = conversion(ws, account, offerC, new BigDecimal("100.00"), null, false);
        UUID convD = conversion(ws, account, offerD, new BigDecimal("100.00"), null, false);
        UUID convE = conversion(ws, account, offerE, null, null, false);
        UUID convF = conversion(ws, account, offerF, new BigDecimal("100.00"), null, false);
        UUID convTest = conversion(ws, account, offerA, new BigDecimal("100.00"), null, true);

        RecalculationResult first = recalculationService.recalc(ws.getId(), owner.getId(), null,
                LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 20));

        assertEquals(9, first.examined());
        assertEquals(1, first.observations());
        assertEquals(1, first.ledgerEntries());
        assertEquals(3, first.estimateUpdated()); // convA (ACTIVE 10.00), convAPlatform (SUPERSEDED 5.00), convE (FIXED 3.50)
        assertEquals(0, first.unchanged());
        assertEquals(2, first.skippedNoRule()); // convC (no rule) + convF (rule window does not cover date)
        assertEquals(1, first.skippedNoBase()); // convANoBase
        assertEquals(1, first.skippedUnsupportedRule()); // convD (TIERED, explicitly counted)
        assertEquals(1, first.skippedRuleConflict()); // convB (two overlapping rules)
        assertEquals(1, first.skippedNotEligible()); // convTest
        assertEquals(0, first.errors());

        assertEquals(1, count("SELECT COUNT(*) FROM commission_estimates WHERE workspace_id=? AND conversion_id=? AND status='ACTIVE' AND estimated_amount=10.000000 AND currency='USD' AND rule_snapshot_hash IS NOT NULL", ws.getId(), convA));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_estimates WHERE workspace_id=? AND conversion_id=? AND status='SUPERSEDED' AND estimated_amount=5.000000", ws.getId(), convAPlatform));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_estimates WHERE workspace_id=? AND conversion_id=? AND status='ACTIVE' AND estimated_amount=3.500000 AND base_amount IS NULL", ws.getId(), convE));
        assertEquals(3, count("SELECT COUNT(*) FROM commission_estimates WHERE workspace_id=?", ws.getId()));
        assertEquals(0, count("SELECT COUNT(*) FROM commission_estimates WHERE workspace_id=? AND conversion_id IN (?,?,?,?,?,?)", ws.getId(), convANoBase, convB, convC, convD, convF, convTest));

        // ledger backfill from platform commission facts on convAPlatform: one observation + one PENDING entry
        assertEquals(1, count("SELECT COUNT(*) FROM commission_platform_observations WHERE workspace_id=? AND conversion_id=?", ws.getId(), convAPlatform));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_transactions WHERE workspace_id=? AND conversion_id=? AND entry_type='PLATFORM_COMMISSION' AND status='PENDING'", ws.getId(), convAPlatform));

        // second run: observation replay is duplicate, estimates unchanged -> all counters stable
        RecalculationResult second = recalculationService.recalc(ws.getId(), owner.getId(), null,
                LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 20));
        assertEquals(0, second.observations());
        assertEquals(0, second.ledgerEntries());
        assertEquals(0, second.estimateUpdated());
        assertEquals(3, second.unchanged());
        assertEquals(2, second.skippedNoRule());
        assertEquals(1, second.skippedNoBase());
        assertEquals(1, second.skippedUnsupportedRule());
        assertEquals(1, second.skippedRuleConflict());
        assertEquals(1, second.skippedNotEligible());
        assertEquals(0, second.errors());
        assertEquals(3, count("SELECT COUNT(*) FROM commission_estimates WHERE workspace_id=?", ws.getId()));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_platform_observations WHERE workspace_id=? AND conversion_id=?", ws.getId(), convAPlatform));
    }

    @Test
    void shouldBackfillReversalForReversedConversionAndStayIdempotent() {
        Workspace ws = workspaceRepository.saveAndFlush(new Workspace("RecalcRev", "rr-" + UUID.randomUUID()));
        UserAccount owner = createActiveUser("recalc-rev-owner");
        createMembership(owner, ws, "OWNER");
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                ws.getId(), networkId, "Account " + UUID.randomUUID(),
                "pub-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        UUID offer = offer(ws, account, "R");
        rule(ws, offer, CommissionRuleType.PERCENTAGE, new BigDecimal("10.00"), LocalDate.of(2027, 1, 1), null);
        Instant now = Instant.now();
        // REVERSED conversion WITH a prior APPROVED platform entry -> recalc appends platform REVERSAL, fact becomes REVERSED
        UUID rev = seededConversion(ws, account, offer, ConversionStatus.REVERSED, new BigDecimal("100.00"), new BigDecimal("9.60"));
        ledgerService.ingestObservation(ws.getId(), new CommissionLedgerService.ObservationCommand(rev, offer, null, account.getId(),
                ObservationStatus.APPROVED, new BigDecimal("100.00"), "USD", new BigDecimal("9.60"), "USD",
                now.minusSeconds(3600), DAY, DAY, ObservationSourceKind.EVENT, "seed-approved", null));
        // REVERSED conversion WITHOUT prior entry -> still skippedNotEligible, no amount/entry
        UUID revNoPrior = seededConversion(ws, account, offer, ConversionStatus.REVERSED, new BigDecimal("50.00"), new BigDecimal("4.80"));

        RecalculationResult first = recalculationService.recalc(ws.getId(), owner.getId(), null, LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 20));
        assertEquals(2, first.examined());
        assertEquals(1, first.skippedNotEligible());
        assertEquals(1, first.observations());
        assertEquals(1, first.ledgerEntries());
        assertEquals(0, first.errors());
        assertEquals(1, count("SELECT COUNT(*) FROM commission_transactions WHERE workspace_id=? AND conversion_id=? AND entry_type='REVERSAL' AND status='POSTED' AND origin='PLATFORM' AND amount=-9.60", ws.getId(), rev));
        assertEquals(1, count("SELECT COUNT(*) FROM commission_transactions WHERE workspace_id=? AND conversion_id=? AND entry_type='PLATFORM_COMMISSION' AND status='APPROVED'", ws.getId(), rev));
        assertEquals(2, count("SELECT COUNT(*) FROM commission_transactions WHERE workspace_id=? AND conversion_id=?", ws.getId(), rev));
        assertEquals("REVERSED", jdbc.queryForObject("SELECT status FROM commission_current_state WHERE conversion_id=?", String.class, rev));
        assertEquals(0, count("SELECT COUNT(*) FROM commission_transactions WHERE workspace_id=? AND conversion_id=?", ws.getId(), revNoPrior));

        // idempotent second run: no new observation, no duplicate REVERSAL
        RecalculationResult second = recalculationService.recalc(ws.getId(), owner.getId(), null, LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 20));
        assertEquals(0, second.observations());
        assertEquals(0, second.ledgerEntries());
        assertEquals(1, second.skippedNotEligible());
        assertEquals(2, count("SELECT COUNT(*) FROM commission_transactions WHERE workspace_id=? AND conversion_id=?", ws.getId(), rev));
        assertEquals("REVERSED", jdbc.queryForObject("SELECT status FROM commission_current_state WHERE conversion_id=?", String.class, rev));
    }

    private UUID offer(Workspace ws, NetworkAccount account, String suffix) {
        Program program = programRepository.saveAndFlush(Program.create(
                ws.getId(), account.getId(), null, "Program " + suffix + " " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                ws.getId(), program.getId(), null, "Offer " + suffix, null, "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=" + suffix.hashCode() + "&c=2&url=", null, List.of("US"), null, "USD", null, null, null));
        return offer.getId();
    }

    private void rule(Workspace ws, UUID offerId, CommissionRuleType type, BigDecimal rate, LocalDate from, LocalDate to) {
        ruleRepository.saveAndFlush(CommissionRule.create(ws.getId(), offerId, type, rate, "USD", from, to,
                null, null, null, null));
    }

    private UUID seededConversion(Workspace ws, NetworkAccount account, UUID offerId, ConversionStatus status,
                                  BigDecimal amount, BigDecimal commission) {
        Instant now = Instant.now();
        Conversion conversion = Conversion.create(ws.getId(), account.getId(), "CV-" + UUID.randomUUID(), null,
                status, amount, "USD", commission, commission == null ? null : "USD", now, null, null, false, null, now);
        conversion.applyAttribution(null, null, null, null, null, null, null, null, offerId,
                MatchStatus.MATCHED, AttributionLevel.NONE, 1, "v1", DAY, now);
        return conversionRepository.saveAndFlush(conversion).getId();
    }

    private UUID conversion(Workspace ws, NetworkAccount account, UUID offerId, BigDecimal amount,
                            BigDecimal commission, boolean test) {
        Instant now = Instant.now();
        Conversion conversion = Conversion.create(ws.getId(), account.getId(), "CV-" + UUID.randomUUID(), null,
                ConversionStatus.PENDING, amount, "USD", commission, commission == null ? null : "USD",
                now, null, null, test, null, now);
        conversion.applyAttribution(null, null, null, null, null, null, null, null, offerId,
                MatchStatus.MATCHED, AttributionLevel.NONE, 1, "v1", DAY, now);
        return conversionRepository.saveAndFlush(conversion).getId();
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test",
                "RECALC " + prefix, passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private void createMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        membershipRepository.saveAndFlush(membership);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
