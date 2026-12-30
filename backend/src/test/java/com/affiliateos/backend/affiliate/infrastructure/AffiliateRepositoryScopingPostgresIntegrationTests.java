package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;
import com.affiliateos.backend.affiliate.domain.CommissionRuleType;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountCredential;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class AffiliateRepositoryScopingPostgresIntegrationTests {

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void credentialQueriesAreScopedByWorkspace() {
        UUID wsA = createWorkspace("scope-a");
        UUID wsB = createWorkspace("scope-b");
        NetworkAccount accountA = account(wsA, "A");
        NetworkAccount accountB = account(wsB, "B");
        byte[] nonce = new byte[12];
        credentialRepository.saveAndFlush(NetworkAccountCredential.create(
                accountA.getId(), new byte[]{1, 2}, nonce, "k1", 1, null));
        credentialRepository.saveAndFlush(NetworkAccountCredential.create(
                accountB.getId(), new byte[]{3, 4}, nonce, "k1", 1, null));

        assertTrue(credentialRepository.findByAccountIdAndWorkspaceId(accountA.getId(), wsA).isPresent());
        assertTrue(credentialRepository.findByAccountIdAndWorkspaceId(accountA.getId(), wsB).isEmpty());
        assertTrue(credentialRepository.existsByAccountIdAndWorkspaceId(accountA.getId(), wsA));
        assertFalse(credentialRepository.existsByAccountIdAndWorkspaceId(accountA.getId(), wsB));
        assertEquals(Set.of(accountA.getId()), credentialRepository.findExistingAccountIds(
                List.of(accountA.getId(), accountB.getId()), wsA));
        assertEquals(Set.of(accountB.getId()), credentialRepository.findExistingAccountIds(
                List.of(accountA.getId(), accountB.getId()), wsB));
    }

    @Test
    void tierDeletionIsScopedByWorkspaceAndRule() {
        UUID wsA = createWorkspace("tier-a");
        UUID wsB = createWorkspace("tier-b");
        UUID ruleA = tieredRule(wsA, "A");
        UUID ruleB = tieredRule(wsB, "B");
        UUID ruleA2 = tieredRule(wsA, "A2");

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            tierRepository.deleteAllByWorkspaceIdAndRuleId(wsB, ruleA);
            tierRepository.flush();
        });
        assertEquals(2, tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(wsA, ruleA).size(),
                "wrong workspace must not delete tiers");

        tx.executeWithoutResult(status -> {
            tierRepository.deleteAllByWorkspaceIdAndRuleId(wsA, ruleA);
            tierRepository.flush();
        });
        assertEquals(0, tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(wsA, ruleA).size());
        assertEquals(2, tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(wsB, ruleB).size());
        assertEquals(2, tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(wsA, ruleA2).size());
    }

    private UUID tieredRule(UUID workspaceId, String tag) {
        NetworkAccount account = account(workspaceId, tag);
        Program program = programRepository.saveAndFlush(
                Program.create(workspaceId, account.getId(), null, "P " + tag, null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(
                Offer.create(workspaceId, program.getId(), null, "O " + tag, null,
                        "https://a.example", "https://b.example", null, null, null, null, null, null, null));
        CommissionRule rule = ruleRepository.saveAndFlush(
                CommissionRule.create(workspaceId, offer.getId(), CommissionRuleType.TIERED_PERCENTAGE,
                        null, "USD", LocalDate.of(2026, 1, 1), null, null, null, null, null));
        tierRepository.saveAndFlush(CommissionRuleTier.create(workspaceId, rule.getId(), 0,
                BigDecimal.ZERO, new BigDecimal("100"), new BigDecimal("5")));
        tierRepository.saveAndFlush(CommissionRuleTier.create(workspaceId, rule.getId(), 1,
                new BigDecimal("100"), null, new BigDecimal("10")));
        return rule.getId();
    }

    private NetworkAccount account(UUID workspaceId, String label) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        return accountRepository.saveAndFlush(
                NetworkAccount.create(workspaceId, networkId, label, null, "bonusarrive", "v1", null));
    }

    private UUID createWorkspace(String tag) {
        UUID id = UUID.randomUUID();
        String slug = "ws-" + id.toString().substring(0, 12);
        jdbcTemplate.update(
                "INSERT INTO workspaces (id, name, slug, status) VALUES (?, ?, ?, 'ACTIVE')",
                id, "Workspace " + tag, slug);
        return id;
    }
}
