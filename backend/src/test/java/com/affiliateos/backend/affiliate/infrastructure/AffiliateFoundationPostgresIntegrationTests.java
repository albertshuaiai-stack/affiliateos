package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.AffiliateSourceType;
import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleStatus;
import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;
import com.affiliateos.backend.affiliate.domain.CommissionRuleType;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountCredential;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import com.affiliateos.backend.affiliate.domain.NetworkAccountSyncStatus;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.OfferStatus;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.domain.ProgramStatus;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class AffiliateFoundationPostgresIntegrationTests {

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository accountRepository;

    @Autowired
    private NetworkAccountCredentialRepository credentialRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private CommissionRuleRepository ruleRepository;

    @Autowired
    private CommissionRuleTierRepository tierRepository;

    @Test
    void shouldSeedOnlyBonusArriveAndExpectedAffiliatePermissions() {
        List<Map<String, Object>> networks = jdbcTemplate.queryForList(
                "SELECT code, name, website_url, default_currency, status FROM affiliate_networks ORDER BY code"
        );
        assertEquals(1, networks.size(), "Phase A seed must contain only BonusArrive");
        Map<String, Object> seed = networks.get(0);
        assertEquals("bonusarrive", seed.get("code"));
        assertEquals("BonusArrive", seed.get("name"));
        assertEquals("https://www.bonusarrive.com", seed.get("website_url"));
        assertEquals("USD", seed.get("default_currency"));
        assertEquals("ACTIVE", seed.get("status"));

        assertEquals(Set.of("affiliate:read", "affiliate:manage", "affiliate:credentials_manage"),
                affiliatePermissionsOf("OWNER"));
        assertEquals(Set.of("affiliate:read", "affiliate:manage"), affiliatePermissionsOf("ADMIN"));
        assertEquals(Set.of("affiliate:read"), affiliatePermissionsOf("MEMBER"));
        assertEquals(3, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM permissions WHERE code LIKE 'affiliate:%'", Integer.class));
        assertEquals(6, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id "
                        + "WHERE p.code LIKE 'affiliate:%'", Integer.class),
                "OWNER 3 + ADMIN 2 + MEMBER 1");
    }

    @Test
    void shouldPersistEntitiesWithDefaultsAndRoundTripJsonAndBinaryColumns() {
        UUID workspaceId = createWorkspace("persist");

        NetworkAccount account = accountRepository.saveAndFlush(
                NetworkAccount.create(workspaceId, bonusArriveId(), " Main account ", " ext-4216 ", "bonusarrive", "v1", null));
        assertEquals("Main account", account.getLabel());
        assertEquals("ext-4216", account.getExternalAccountId());
        assertEquals(NetworkAccountStatus.ACTIVE, account.getStatus());
        assertEquals(NetworkAccountSyncStatus.NEVER_SYNCED, account.getSyncStatus());
        assertNotNull(account.getCreatedAt());

        byte[] cipher = "ciphertext-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] nonce = new byte[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11};
        credentialRepository.saveAndFlush(
                NetworkAccountCredential.create(account.getId(), cipher, nonce, "k1", 2, null));
        NetworkAccountCredential loadedCredential = credentialRepository
                .findByAccountIdAndWorkspaceId(account.getId(), workspaceId).orElseThrow();
        assertArrayEquals(cipher, loadedCredential.getPayloadCiphertext());
        assertArrayEquals(nonce, loadedCredential.getPayloadNonce());
        assertEquals(1, loadedCredential.getCredentialVersion());
        assertEquals(2, loadedCredential.getCredentialSchemaVersion());
        assertEquals("k1", loadedCredential.getKeyVersion());

        Program program = programRepository.saveAndFlush(
                Program.create(workspaceId, account.getId(), "prog-1", "Brand program", "Brand Inc",
                        "https://brand.example", Map.of("category", "retail"), null, null));
        assertEquals(Map.of("category", "retail"), program.getPlatformPayload());
        assertEquals("1", program.getPlatformSchemaVersion());
        assertEquals(ProgramStatus.ACTIVE, program.getStatus());
        assertEquals(AffiliateSourceType.MANUAL, program.getSource());

        Offer offer = offerRepository.saveAndFlush(
                Offer.create(workspaceId, program.getId(), "ad-68953", "Brand offer", "desc",
                        "https://brand.example/landing",
                        "https://www.bonusarrive.com/link?ad=68953&c=4216&url=",
                        null, List.of("US", "CA"), "retail", "usd",
                        Map.of("source", "manual"), "1", null));
        Offer loadedOffer = offerRepository.findByIdAndWorkspaceId(offer.getId(), workspaceId).orElseThrow();
        assertEquals(List.of("US", "CA"), loadedOffer.getCountries());
        assertEquals("USD", loadedOffer.getCurrency());
        assertEquals(Map.of("source", "manual"), loadedOffer.getPlatformPayload());
        assertEquals(OfferStatus.ACTIVE, loadedOffer.getStatus());
        assertEquals(AffiliateSourceType.MANUAL, loadedOffer.getSource());

        CommissionRule rule = ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.PERCENTAGE,
                        new BigDecimal("12.5"), "USD", LocalDate.of(2026, 1, 1), null,
                        "ext-rule", null, null, null));
        CommissionRule loadedRule = ruleRepository.findByIdAndWorkspaceId(rule.getId(), workspaceId).orElseThrow();
        assertEquals(1, loadedRule.getVersion());
        assertEquals(CommissionRuleStatus.ACTIVE, loadedRule.getStatus());
        assertEquals(0, loadedRule.getRate().compareTo(new BigDecimal("12.5")));
        assertEquals(LocalDate.of(2026, 1, 1), loadedRule.getEffectiveFrom());

        CommissionRule tieredRule = ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.TIERED_PERCENTAGE,
                        null, "USD", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                        null, null, null, null));
        tierRepository.saveAndFlush(
                CommissionRuleTier.create(workspaceId, tieredRule.getId(), 0,
                        new BigDecimal("0"), new BigDecimal("100"), new BigDecimal("5")));
        tierRepository.saveAndFlush(
                CommissionRuleTier.create(workspaceId, tieredRule.getId(), 1,
                        new BigDecimal("100"), null, new BigDecimal("10")));
        List<CommissionRuleTier> tiers = tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(workspaceId, tieredRule.getId());
        assertEquals(2, tiers.size());
        assertEquals(0, tiers.get(0).getTierOrder());
        assertEquals(0, tiers.get(0).getRate().compareTo(new BigDecimal("5")));
        assertNull(tiers.get(1).getToAmount());
    }

    @Test
    void shouldEnforceNetworkAccountAndCredentialConstraints() {
        UUID workspaceId = createWorkspace("acct");
        NetworkAccount account = newAccount(workspaceId, "L1", "ext-1");

        assertThrows(DataIntegrityViolationException.class, () -> accountRepository.saveAndFlush(
                NetworkAccount.create(workspaceId, bonusArriveId(), "L1", null, null, null, null)));
        assertThrows(DataIntegrityViolationException.class, () -> accountRepository.saveAndFlush(
                NetworkAccount.create(workspaceId, bonusArriveId(), "L2", "ext-1", null, null, null)));

        UUID otherWorkspace = createWorkspace("acct-other");
        newAccount(otherWorkspace, "L2", "ext-1");

        assertTrue(accountRepository.findByIdAndWorkspaceId(account.getId(), workspaceId).isPresent());
        assertTrue(accountRepository.findByIdAndWorkspaceId(account.getId(), otherWorkspace).isEmpty());

        NetworkAccount rawAccount = newAccount(workspaceId, "raw", "ext-raw");
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO network_account_credentials (account_id, payload_ciphertext, payload_nonce, key_version) "
                        + "VALUES (?, ?, ?, ?)",
                rawAccount.getId(), new byte[]{1}, new byte[11], "k1"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO network_account_credentials (account_id, payload_ciphertext, payload_nonce, key_version) "
                        + "VALUES (?, ?, ?, ?)",
                rawAccount.getId(), new byte[0], new byte[12], "k1"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO network_account_credentials (account_id, payload_ciphertext, payload_nonce, key_version) "
                        + "VALUES (?, ?, ?, ?)",
                rawAccount.getId(), new byte[]{1}, new byte[12], "   "));

        byte[] validNonce = new byte[12];
        jdbcTemplate.update(
                "INSERT INTO network_account_credentials (account_id, payload_ciphertext, payload_nonce, key_version) "
                        + "VALUES (?, ?, ?, ?)",
                rawAccount.getId(), new byte[]{1, 2, 3}, validNonce, "k1");
        assertEquals(1, countCredentials(rawAccount.getId()));

        jdbcTemplate.update("DELETE FROM network_accounts WHERE id = ?", rawAccount.getId());
        assertEquals(0, countCredentials(rawAccount.getId()), "credentials must cascade with account delete");
    }

    @Test
    void shouldEnforceProgramAndOfferTenantAndValueConstraints() {
        UUID wsA = createWorkspace("pa");
        UUID wsB = createWorkspace("pb");
        NetworkAccount accountA = newAccount(wsA, "A", "extA");
        NetworkAccount accountB = newAccount(wsB, "B", "extB");

        Program programA = programRepository.saveAndFlush(
                Program.create(wsA, accountA.getId(), "ext-prog", "Prog A", "Adv",
                        "https://adv.example", null, null, null));
        assertThrows(DataIntegrityViolationException.class, () -> programRepository.saveAndFlush(
                Program.create(wsA, accountA.getId(), "ext-prog", "Prog A2", null, null, null, null, null)));
        programRepository.saveAndFlush(
                Program.create(wsA, accountA.getId(), null, "P2", null, null, null, null, null));
        programRepository.saveAndFlush(
                Program.create(wsA, accountA.getId(), null, "P3", null, null, null, null, null));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO programs (workspace_id, network_account_id, name, program_url) "
                        + "VALUES (?, ?, 'Bad URL', 'javascript:alert(1)')",
                wsA, accountA.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO programs (workspace_id, network_account_id, name, status) VALUES (?, ?, 'Bad status', 'BOGUS')",
                wsA, accountA.getId()));

        Program programB = programRepository.saveAndFlush(
                Program.create(wsB, accountB.getId(), null, "Prog B", null, null, null, null, null));
        assertThrows(DataIntegrityViolationException.class, () -> programRepository.saveAndFlush(
                Program.create(wsB, accountA.getId(), null, "Cross account", null, null, null, null, null)));
        assertThrows(DataIntegrityViolationException.class, () -> offerRepository.saveAndFlush(
                Offer.create(wsA, programB.getId(), null, "Cross program", null,
                        "https://a.example", "https://b.example", null, null, null, null, null, null, null)));

        Offer offerA = offerRepository.saveAndFlush(
                Offer.create(wsA, programA.getId(), "ext-offer", "Offer A", "desc",
                        "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2",
                        null, List.of("US"), "retail", "USD", null, null, null));
        assertThrows(DataIntegrityViolationException.class, () -> offerRepository.saveAndFlush(
                Offer.create(wsA, programA.getId(), "ext-offer", "Offer A2", null,
                        "https://a.example", "https://b.example", null, null, null, null, null, null, null)));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO offers (workspace_id, program_id, name, landing_url, tracking_url) "
                        + "VALUES (?, ?, 'Bad landing', 'javascript:alert(1)', 'https://b.example')",
                wsA, programA.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO offers (workspace_id, program_id, name, landing_url, tracking_url) "
                        + "VALUES (?, ?, 'Bad tracking', 'https://a.example', 'data:text/html,x')",
                wsA, programA.getId()));
        String tooManyCountries = "[" + IntStream.rangeClosed(1, 51).mapToObj(i -> "\"US\"")
                .collect(Collectors.joining(",")) + "]";
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO offers (workspace_id, program_id, name, landing_url, tracking_url, countries) "
                        + "VALUES (?, ?, 'Too many countries', 'https://a.example', 'https://b.example', ?::jsonb)",
                wsA, programA.getId(), tooManyCountries));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO offers (workspace_id, program_id, name, landing_url, tracking_url, currency) "
                        + "VALUES (?, ?, 'Bad currency', 'https://a.example', 'https://b.example', 'usd')",
                wsA, programA.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO offers (workspace_id, program_id, name, landing_url, tracking_url, countries) "
                        + "VALUES (?, ?, 'Bad countries', 'https://a.example', 'https://b.example', '{\"US\":1}'::jsonb)",
                wsA, programA.getId()));
        assertNotNull(offerA.getId());
    }

    @Test
    void shouldEnforceCommissionRuleAndTierConstraints() {
        UUID workspaceId = createWorkspace("rule");
        UUID otherWorkspace = createWorkspace("rule-other");
        NetworkAccount account = newAccount(workspaceId, "R", "extR");
        Program program = programRepository.saveAndFlush(
                Program.create(workspaceId, account.getId(), null, "P", null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(
                Offer.create(workspaceId, program.getId(), null, "O", null,
                        "https://a.example", "https://b.example", null, null, null, null, null, null, null));

        CommissionRule percentage = ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.PERCENTAGE,
                        new BigDecimal("12.5"), "USD", LocalDate.of(2026, 1, 1), null, "ext-1", null, null, null));
        CommissionRule fixed = ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.FIXED_AMOUNT,
                        new BigDecimal("5.50"), "usd", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                        null, Map.of("k", "v"), "1", null));
        assertEquals("USD", fixed.getCurrency());

        assertThrows(DataIntegrityViolationException.class, () -> ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.PERCENTAGE,
                        new BigDecimal("5"), "USD", LocalDate.of(2026, 3, 1), null, "ext-1", null, null, null)));

        // DB-level CHECK constraints (bypass domain validation with raw SQL).
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from) "
                        + "VALUES (?, ?, 'PERCENTAGE', NULL, 'USD', DATE '2026-01-01')", workspaceId, offer.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from) "
                        + "VALUES (?, ?, 'PERCENTAGE', 101, 'USD', DATE '2026-01-01')", workspaceId, offer.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from) "
                        + "VALUES (?, ?, 'FIXED_AMOUNT', NULL, 'USD', DATE '2026-01-01')", workspaceId, offer.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from) "
                        + "VALUES (?, ?, 'TIERED_PERCENTAGE', 12, 'USD', DATE '2026-01-01')", workspaceId, offer.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from, effective_to) "
                        + "VALUES (?, ?, 'PERCENTAGE', 5, 'USD', DATE '2026-02-01', DATE '2026-01-31')", workspaceId, offer.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from) "
                        + "VALUES (?, ?, 'PERCENTAGE', 5, 'usd', DATE '2026-01-01')", workspaceId, offer.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rules (workspace_id, offer_id, rule_type, rate, currency, effective_from, version) "
                        + "VALUES (?, ?, 'PERCENTAGE', 5, 'USD', DATE '2026-01-01', 0)", workspaceId, offer.getId()));

        CommissionRule tiered = ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.TIERED_PERCENTAGE,
                        null, "USD", LocalDate.of(2026, 4, 1), null, null, null, null, null));
        CommissionRuleTier firstTier = tierRepository.saveAndFlush(
                CommissionRuleTier.create(workspaceId, tiered.getId(), 0,
                        new BigDecimal("0"), new BigDecimal("100"), new BigDecimal("5")));
        tierRepository.saveAndFlush(
                CommissionRuleTier.create(workspaceId, tiered.getId(), 1,
                        new BigDecimal("100"), null, new BigDecimal("10")));

        assertThrows(DataIntegrityViolationException.class, () -> tierRepository.saveAndFlush(
                CommissionRuleTier.create(workspaceId, tiered.getId(), 0,
                        new BigDecimal("0"), new BigDecimal("50"), new BigDecimal("5"))));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rule_tiers (workspace_id, rule_id, tier_order, from_amount, to_amount, rate) "
                        + "VALUES (?, ?, 2, 100, 50, 5)", workspaceId, tiered.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rule_tiers (workspace_id, rule_id, tier_order, from_amount, rate) "
                        + "VALUES (?, ?, 2, 0, 150)", workspaceId, tiered.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO commission_rule_tiers (workspace_id, rule_id, tier_order, from_amount, rate) "
                        + "VALUES (?, ?, 2, 0, 5)", otherWorkspace, tiered.getId()));

        jdbcTemplate.update("DELETE FROM commission_rules WHERE id = ?", tiered.getId());
        assertEquals(0, tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(workspaceId, tiered.getId()).size(),
                "tiers must cascade with rule delete");
        assertNotNull(firstTier.getId());
        assertNotNull(percentage.getId());
    }

    private Set<String> affiliatePermissionsOf(String roleCode) {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT p.code FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                        + "JOIN permissions p ON p.id = rp.permission_id "
                        + "WHERE r.code = ? AND p.code LIKE 'affiliate:%'",
                String.class, roleCode));
    }

    private UUID createWorkspace(String tag) {
        UUID id = UUID.randomUUID();
        String slug = "ws-" + id.toString().substring(0, 12);
        jdbcTemplate.update(
                "INSERT INTO workspaces (id, name, slug, status) VALUES (?, ?, ?, 'ACTIVE')",
                id, "Workspace " + tag, slug);
        return id;
    }

    private UUID bonusArriveId() {
        return networkRepository.findByCode("bonusarrive").orElseThrow().getId();
    }

    private NetworkAccount newAccount(UUID workspaceId, String label, String externalAccountId) {
        return accountRepository.saveAndFlush(NetworkAccount.create(
                workspaceId, bonusArriveId(), label, externalAccountId, "bonusarrive", "v1", null));
    }

    private int countCredentials(UUID accountId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM network_account_credentials WHERE account_id = ?", Integer.class, accountId);
        return count == null ? 0 : count;
    }
}
