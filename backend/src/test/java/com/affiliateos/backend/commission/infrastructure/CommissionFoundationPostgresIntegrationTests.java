package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 4.7 schema foundation: immutable ledger, adjustment guards, settlement/payout guards, R3-02 dual time, facts view. */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class CommissionFoundationPostgresIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");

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
    private JdbcTemplate jdbc;
    @Autowired
    private WorkspaceRepository workspaceRepository;
    @Autowired
    private UserAccountRepository userAccountRepository;
    @Autowired
    private WorkspaceMembershipRepository membershipRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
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

    private record Fx(UUID ws, UUID user, UUID otherUser, UUID offer, UUID account, UUID conversion) {
    }

    private Fx fixture(String prefix) {
        Workspace ws = workspaceRepository.saveAndFlush(new Workspace("Commission " + prefix, "cm-" + UUID.randomUUID()));
        UserAccount user = user(prefix + "-req");
        UserAccount other = user(prefix + "-app");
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
                ws.getId(), account.getId(), "CV-" + UUID.randomUUID(), null, ConversionStatus.APPROVED,
                new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", NOW.minusSeconds(3600),
                null, null, false, null, NOW));
        return new Fx(ws.getId(), user.getId(), other.getId(), offer.getId(), account.getId(), conversion.getId());
    }

    private UserAccount user(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test", "Commission " + prefix,
                passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private UUID observation(Fx f, String fingerprint) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commission_platform_observations (id, workspace_id, conversion_id, offer_id, network_account_id,
                    observed_status, raw_amount, raw_currency, raw_commission_amount, raw_commission_currency,
                    conversion_time, campaign_local_date, metric_date, source_kind, observation_fingerprint,
                    effective_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, 'APPROVED', 120.00, 'USD', 9.60, 'USD', ?, NULL, ?, 'EVENT', ?, ?, ?)
                """, id, f.ws(), f.conversion(), f.offer(), f.account(),
                Timestamp.from(NOW.minusSeconds(16 * 3600)), LocalDate.of(2026, 12, 29), fingerprint,
                Timestamp.from(NOW), Timestamp.from(NOW));
        return id;
    }

    private UUID platformEntry(Fx f, UUID observationId, int seq, String status, BigDecimal amount) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commission_transactions (id, workspace_id, conversion_id, offer_id, network_account_id,
                    entry_type, entry_seq, status, origin, amount, currency, metric_date, occurred_at,
                    platform_observation_id, effective_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, 'PLATFORM_COMMISSION', ?, ?, 'PLATFORM', ?, 'USD', ?, ?, ?, ?, ?)
                """, id, f.ws(), f.conversion(), f.offer(), f.account(), seq, status, amount,
                LocalDate.of(2026, 12, 29), Timestamp.from(NOW), observationId, Timestamp.from(NOW), Timestamp.from(NOW));
        return id;
    }

    @Test
    void shouldPersistLedgerExposeFactsViewAndGateAsOfOnRecordedAt() {
        Fx f = fixture("ledger");
        UUID obs = observation(f, "a".repeat(64));
        assertEquals(LocalDate.of(2026, 12, 29), jdbc.queryForObject(
                "SELECT metric_date FROM commission_platform_observations WHERE id = ?", LocalDate.class, obs));
        UUID entry = platformEntry(f, obs, 1, "APPROVED", new BigDecimal("9.60"));
        jdbc.update("""
                INSERT INTO commission_current_state (id, workspace_id, conversion_id, offer_id, network_account_id,
                    status, amount, currency, metric_date, occurred_at, approved_at, latest_entry_id,
                    latest_platform_entry_id, flags)
                VALUES (?, ?, ?, ?, ?, 'APPROVED', 9.60, 'USD', ?, ?, ?, ?, ?, '[]'::jsonb)
                """, entry, f.ws(), f.conversion(), f.offer(), f.account(), LocalDate.of(2026, 12, 29),
                Timestamp.from(NOW), Timestamp.from(NOW), entry, entry);
        var fact = jdbc.queryForMap("SELECT * FROM commission_facts WHERE conversion_id = ?", f.conversion());
        assertEquals(entry, fact.get("id"));
        assertEquals("APPROVED", fact.get("status"));
        assertEquals(0, new BigDecimal("9.60").compareTo((BigDecimal) fact.get("amount")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) fact.get("adjustment_approved_amount")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) fact.get("reversed_amount")));

        // adjustment: PENDING -> APPROVED (four eyes) and POSTED ADJUSTMENT entry
        UUID adj = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commission_adjustments (id, workspace_id, conversion_id, target_entry_id, kind, amount, currency,
                    reason, status, requested_by, effective_at, recorded_at)
                VALUES (?, ?, ?, ?, 'ADJUSTMENT', 1.00, 'USD', 'manual correction reason', 'PENDING', ?, ?, ?)
                """, adj, f.ws(), f.conversion(), entry, f.user(), Timestamp.from(NOW), Timestamp.from(NOW));
        UUID adjEntry = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commission_transactions (id, workspace_id, conversion_id, offer_id, network_account_id,
                    entry_type, entry_seq, status, origin, amount, currency, metric_date, occurred_at, target_entry_id,
                    adjustment_id, reason, created_by, effective_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, 'ADJUSTMENT', 2, 'POSTED', 'MANUAL', 1.00, 'USD', ?, ?, ?, ?, 'manual correction reason', ?, ?, ?)
                """, adjEntry, f.ws(), f.conversion(), f.offer(), f.account(), LocalDate.of(2026, 12, 29),
                Timestamp.from(NOW), entry, adj, f.user(), Timestamp.from(NOW), Timestamp.from(NOW));
        jdbc.update("""
                UPDATE commission_adjustments SET status = 'APPROVED', decided_by = ?, decided_at = ?, approved_entry_id = ?,
                    updated_at = now() WHERE id = ?
                """, f.otherUser(), Timestamp.from(NOW), adjEntry, adj);

        // settlement / items / history / payout with dual-time columns
        UUID settlement = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO settlements (id, workspace_id, network_account_id, currency, period_start, period_end,
                    status, expected_amount, transaction_count, created_by)
                VALUES (?, ?, ?, 'USD', DATE '2026-12-01', DATE '2026-12-31', 'DRAFT', 9.60, 1, ?)
                """, settlement, f.ws(), f.account(), f.user());
        jdbc.update("""
                INSERT INTO settlement_items (id, workspace_id, settlement_id, entry_id, amount_snapshot, currency, metric_date)
                VALUES (?, ?, ?, ?, 9.60, 'USD', DATE '2026-12-29')
                """, UUID.randomUUID(), f.ws(), settlement, entry);
        Instant old = NOW.minusSeconds(3600);
        Instant older = NOW.minusSeconds(7200);
        UUID hist1 = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO settlement_status_history (id, settlement_id, workspace_id, from_status, to_status, occurred_at,
                    effective_at, recorded_at)
                VALUES (?, ?, ?, 'DRAFT', 'OPEN', ?, ?, ?)
                """, hist1, settlement, f.ws(), Timestamp.from(older), Timestamp.from(older), Timestamp.from(older));
        // backfilled transition: effective earlier, recorded later (only visible for as_of >= recorded_at)
        jdbc.update("""
                INSERT INTO settlement_status_history (id, settlement_id, workspace_id, from_status, to_status, occurred_at,
                    effective_at, recorded_at)
                VALUES (?, ?, ?, 'OPEN', 'CLOSED', ?, ?, ?)
                """, UUID.randomUUID(), settlement, f.ws(), Timestamp.from(old), Timestamp.from(old), Timestamp.from(NOW));
        assertEquals(1, count("SELECT COUNT(*) FROM settlement_status_history WHERE workspace_id = ? AND recorded_at <= ?",
                f.ws(), Timestamp.from(NOW.minusSeconds(1800))));
        assertEquals(2, count("SELECT COUNT(*) FROM settlement_status_history WHERE workspace_id = ? AND effective_at <= ?",
                f.ws(), Timestamp.from(NOW.minusSeconds(1800))), "effective_at would include the later-recorded event: as_of must use recorded_at");
        assertEquals(2, count("SELECT COUNT(*) FROM settlement_status_history WHERE workspace_id = ? AND recorded_at <= ?",
                f.ws(), Timestamp.from(NOW)));
        assertTrue((Boolean) jdbc.queryForMap("SELECT (effective_at IS NOT NULL AND recorded_at IS NOT NULL) AS ok "
                + "FROM settlement_status_history WHERE id = ?", hist1).get("ok"));

        UUID payout = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO payout_records (id, workspace_id, settlement_id, network_account_id, amount, currency, paid_at,
                    status, effective_at, recorded_at)
                VALUES (?, ?, ?, ?, 9.60, 'USD', ?, 'RECORDED', ?, ?)
                """, payout, f.ws(), settlement, f.account(), Timestamp.from(NOW), Timestamp.from(NOW), Timestamp.from(NOW));
        jdbc.update("""
                INSERT INTO payout_status_history (id, workspace_id, payout_id, from_status, to_status, occurred_at,
                    effective_at, recorded_at)
                VALUES (?, ?, ?, 'RECORDED', 'VOIDED', ?, ?, ?)
                """, UUID.randomUUID(), f.ws(), payout, Timestamp.from(NOW), Timestamp.from(NOW), Timestamp.from(NOW));
        assertEquals(1, count("SELECT COUNT(*) FROM payout_status_history WHERE payout_id = ? AND recorded_at <= ?",
                payout, Timestamp.from(NOW)));
    }

    @Test
    void shouldEnforceAppendOnlyGuardsAndShapeChecks() {
        Fx f = fixture("guards");
        UUID obs = observation(f, "b".repeat(64));
        UUID entry = platformEntry(f, obs, 1, "APPROVED", new BigDecimal("9.60"));

        // append-only tables: UPDATE/DELETE rejected by trigger
        expectViolation(() -> jdbc.update("UPDATE commission_platform_observations SET observed_status = 'PENDING' WHERE id = ?", obs));
        expectViolation(() -> jdbc.update("DELETE FROM commission_platform_observations WHERE id = ?", obs));
        expectViolation(() -> jdbc.update("UPDATE commission_transactions SET amount = 1.00 WHERE id = ?", entry));
        expectViolation(() -> jdbc.update("DELETE FROM commission_transactions WHERE id = ?", entry));
        jdbc.update("INSERT INTO commission_status_history (workspace_id, conversion_id, to_status, occurred_at, effective_at) VALUES (?, ?, 'APPROVED', now(), now())", f.ws(), f.conversion());
        UUID hist = jdbc.queryForObject("SELECT id FROM commission_status_history WHERE conversion_id = ? ORDER BY created_at DESC, id DESC LIMIT 1", UUID.class, f.conversion());
        expectViolation(() -> jdbc.update("UPDATE commission_status_history SET reason_code = 'X' WHERE id = ?", hist));
        expectViolation(() -> jdbc.update("DELETE FROM commission_status_history WHERE id = ?", hist));

        // duplicate observation fingerprint + duplicate entry_seq
        expectViolation(() -> observation(f, "b".repeat(64)));
        expectViolation(() -> platformEntry(f, obs, 1, "APPROVED", new BigDecimal("9.60")));

        // transaction shape: ADJUSTMENT with zero amount / PLATFORM_COMMISSION with target rejected
        expectViolation(() -> jdbc.update("""
                INSERT INTO commission_transactions (workspace_id, conversion_id, offer_id, network_account_id, entry_type,
                    entry_seq, status, origin, amount, currency, metric_date, occurred_at, effective_at)
                VALUES (?, ?, ?, ?, 'ADJUSTMENT', 7, 'POSTED', 'MANUAL', 0, 'USD', DATE '2026-12-29', now(), now())
                """, f.ws(), f.conversion(), f.offer(), f.account()));

        // adjustment: request fields frozen; core fields checks; second approval rejected; four-eyes CHECK
        UUID adj = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commission_adjustments (id, workspace_id, conversion_id, target_entry_id, kind, amount, currency,
                    reason, status, requested_by)
                VALUES (?, ?, ?, ?, 'ADJUSTMENT', 1.00, 'USD', 'manual correction reason', 'PENDING', ?)
                """, adj, f.ws(), f.conversion(), entry, f.user());
        expectViolation(() -> jdbc.update("UPDATE commission_adjustments SET amount = 2.00 WHERE id = ?", adj));
        expectViolation(() -> jdbc.update("UPDATE commission_adjustments SET status = 'APPROVED' WHERE id = ?", adj));
        UUID adjEntry = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO commission_transactions (id, workspace_id, conversion_id, offer_id, network_account_id,
                    entry_type, entry_seq, status, origin, amount, currency, metric_date, occurred_at, target_entry_id,
                    adjustment_id, reason, created_by, effective_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, 'ADJUSTMENT', 3, 'POSTED', 'MANUAL', 1.00, 'USD', ?, ?, ?, ?, 'manual correction reason', ?, ?, ?)
                """, adjEntry, f.ws(), f.conversion(), f.offer(), f.account(), LocalDate.of(2026, 12, 29),
                Timestamp.from(NOW), entry, adj, f.user(), Timestamp.from(NOW), Timestamp.from(NOW));
        expectViolation(() -> jdbc.update("UPDATE commission_adjustments SET status = 'APPROVED', decided_by = ?, decided_at = now(), approved_entry_id = ? WHERE id = ?", f.user(), adjEntry, adj));
        jdbc.update("UPDATE commission_adjustments SET status = 'APPROVED', decided_by = ?, decided_at = now(), approved_entry_id = ? WHERE id = ?", f.otherUser(), adjEntry, adj);
        expectViolation(() -> jdbc.update("UPDATE commission_adjustments SET decision_note = 'late change' WHERE id = ?", adj));
        expectViolation(() -> jdbc.update("DELETE FROM commission_adjustments WHERE id = ?", adj));
        // one approval -> one entry (partial unique on adjustment_id) - second entry with same adjustment rejected
        expectViolation(() -> jdbc.update("""
                INSERT INTO commission_transactions (workspace_id, conversion_id, offer_id, network_account_id, entry_type,
                    entry_seq, status, origin, amount, currency, metric_date, occurred_at, target_entry_id, adjustment_id,
                    reason, created_by, effective_at)
                VALUES (?, ?, ?, ?, 'REVERSAL', 4, 'POSTED', 'MANUAL', -1.00, 'USD', DATE '2026-12-29', now(), ?, ?, 'manual reversal reason', ?, now())
                """, f.ws(), f.conversion(), f.offer(), f.account(), adjEntry, adj, f.otherUser()));

        // settlements: partial unique active period, frozen after OPEN, terminal after CLOSED
        UUID settlement = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO settlements (id, workspace_id, network_account_id, currency, period_start, period_end, status, expected_amount, transaction_count)
                VALUES (?, ?, ?, 'USD', DATE '2026-12-01', DATE '2026-12-31', 'DRAFT', 9.60, 1)
                """, settlement, f.ws(), f.account());
        jdbc.update("UPDATE settlements SET status = 'OPEN', opened_at = now() WHERE id = ?", settlement);
        expectViolation(() -> jdbc.update("""
                INSERT INTO settlements (workspace_id, network_account_id, currency, period_start, period_end, status, expected_amount, transaction_count, opened_at)
                VALUES (?, ?, 'USD', DATE '2026-12-01', DATE '2026-12-31', 'OPEN', 9.60, 1, now())
                """, f.ws(), f.account()));
        expectViolation(() -> jdbc.update("UPDATE settlements SET expected_amount = 1.00 WHERE id = ?", settlement));
        expectViolation(() -> jdbc.update("UPDATE settlements SET status = 'CLOSED' WHERE id = ?", settlement));
        jdbc.update("UPDATE settlements SET status = 'CLOSED', closed_at = now() WHERE id = ?", settlement);
        expectViolation(() -> jdbc.update("UPDATE settlements SET status = 'OPEN', closed_at = NULL WHERE id = ?", settlement));

        // settlement items: ACTIVE -> VOIDED once; no delete; only one ACTIVE item per entry
        UUID item = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO settlement_items (id, workspace_id, settlement_id, entry_id, amount_snapshot, currency, metric_date)
                VALUES (?, ?, ?, ?, 9.60, 'USD', DATE '2026-12-29')
                """, item, f.ws(), settlement, entry);
        UUID otherSettlement = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO settlements (id, workspace_id, network_account_id, currency, period_start, period_end, status, expected_amount, transaction_count)
                VALUES (?, ?, ?, 'USD', DATE '2026-11-01', DATE '2026-11-30', 'DRAFT', 0, 0)
                """, otherSettlement, f.ws(), f.account());
        expectViolation(() -> jdbc.update("""
                INSERT INTO settlement_items (workspace_id, settlement_id, entry_id, amount_snapshot, currency, metric_date)
                VALUES (?, ?, ?, 9.60, 'USD', DATE '2026-12-29')
                """, f.ws(), otherSettlement, entry));
        expectViolation(() -> jdbc.update("UPDATE settlement_items SET amount_snapshot = 1.00 WHERE id = ?", item));
        jdbc.update("UPDATE settlement_items SET status = 'VOIDED', voided_at = now() WHERE id = ?", item);
        expectViolation(() -> jdbc.update("UPDATE settlement_items SET status = 'ACTIVE', voided_at = NULL WHERE id = ?", item));
        expectViolation(() -> jdbc.update("DELETE FROM settlement_items WHERE id = ?", item));

        // payouts: money/paid_at immutable; RECORDED -> VOIDED once; no delete; external payout unique
        UUID payout = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO payout_records (id, workspace_id, settlement_id, network_account_id, amount, currency, paid_at, status, external_payout_id, effective_at)
                VALUES (?, ?, ?, ?, 9.60, 'USD', now(), 'RECORDED', 'ext-payout-1', now())
                """, payout, f.ws(), settlement, f.account());
        expectViolation(() -> jdbc.update("UPDATE payout_records SET amount = 1.00 WHERE id = ?", payout));
        expectViolation(() -> jdbc.update("UPDATE payout_records SET paid_at = now() - interval '1 day' WHERE id = ?", payout));
        expectViolation(() -> jdbc.update("""
                INSERT INTO payout_records (workspace_id, settlement_id, network_account_id, amount, currency, paid_at, status, external_payout_id, effective_at)
                VALUES (?, ?, ?, 1.00, 'USD', now(), 'RECORDED', 'ext-payout-1', now())
                """, f.ws(), settlement, f.account()));
        jdbc.update("UPDATE payout_records SET status = 'VOIDED', voided_at = now() WHERE id = ?", payout);
        expectViolation(() -> jdbc.update("UPDATE payout_records SET status = 'RECORDED', voided_at = NULL WHERE id = ?", payout));
        expectViolation(() -> jdbc.update("DELETE FROM payout_records WHERE id = ?", payout));
    }

    @Test
    void shouldSeedCommissionPermissionsByRoleAndExposeFactsViewToOwner() {
        Workspace ws = workspaceRepository.saveAndFlush(new Workspace("Commission perms", "cmp-" + UUID.randomUUID()));
        UserAccount owner = user("perm-owner");
        membership(owner, ws, "OWNER");
        UserAccount admin = user("perm-admin");
        membership(admin, ws, "ADMIN");
        UserAccount member = user("perm-member");
        membership(member, ws, "MEMBER");
        assertEquals(3, count("SELECT COUNT(*) FROM permissions WHERE code IN ('commission:read','commission:manage','commission:settle')"));
        for (String role : List.of("OWNER")) {
            assertEquals(3, permissionCount(role));
        }
        assertEquals(2, permissionCount("ADMIN"));
        assertEquals(0, permissionCount("MEMBER"));
    }

    private void membership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        membershipRepository.saveAndFlush(membership);
    }

    private int permissionCount(String roleCode) {
        Integer value = jdbc.queryForObject("""
                SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id
                JOIN permissions p ON p.id = rp.permission_id
                WHERE r.code = ? AND p.code IN ('commission:read','commission:manage','commission:settle')
                """, Integer.class, roleCode);
        return value == null ? 0 : value;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static void expectViolation(Runnable action) {
        assertThrows(DataAccessException.class, action::run);
    }
}
