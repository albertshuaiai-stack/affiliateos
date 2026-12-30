package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.application.CommissionRuleCommand;
import com.affiliateos.backend.affiliate.application.CommissionRuleManagementService;
import com.affiliateos.backend.affiliate.application.CommissionRuleOverlapException;
import com.affiliateos.backend.affiliate.application.CommissionRuleView;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class CommissionRuleConcurrencyPostgresIntegrationTests {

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
    private CommissionRuleManagementService ruleService;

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
    private NetworkAccountRepository accountRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentOverlappingRuleCreationsAllowOnlyOneWinner() throws Exception {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("Concurrency " + UUID.randomUUID(), "concurrency-" + UUID.randomUUID()));
        UserAccount draftOwner = new UserAccount(
                "owner-" + UUID.randomUUID() + "@example.test",
                "Concurrency owner",
                passwordEncoder.encode("Test-Password-123!"));
        draftOwner.markEmailVerified();
        UserAccount owner = userAccountRepository.saveAndFlush(draftOwner);
        Role ownerRole = roleRepository.findByCode("OWNER").orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, owner);
        membership.assignRole(ownerRole);
        membershipRepository.saveAndFlush(membership);

        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = accountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Concurrency account", null, "bonusarrive", "v1", owner.getId()));
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), account.getId(), null, "Concurrency program", null, null, null, null, owner.getId()));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, "Concurrency offer", null,
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null, null, null, "USD", null, null, owner.getId()));

        CommissionRuleCommand command = new CommissionRuleCommand(
                "PERCENTAGE", new BigDecimal("10"), "USD", "2026-01-01", "2026-12-31", null);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Object> first = executor.submit(() -> createConcurrently(
                    ready, start, workspace.getId(), owner.getId(), offer.getId(), command));
            Future<Object> second = executor.submit(() -> createConcurrently(
                    ready, start, workspace.getId(), owner.getId(), offer.getId(), command));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            Object firstResult = first.get(30, TimeUnit.SECONDS);
            Object secondResult = second.get(30, TimeUnit.SECONDS);
            List<Object> results = List.of(firstResult, secondResult);
            long created = results.stream().filter(CommissionRuleView.class::isInstance).count();
            long overlaps = results.stream().filter(CommissionRuleOverlapException.class::isInstance).count();
            assertEquals(1, created, "exactly one concurrent creation must succeed");
            assertEquals(1, overlaps, "the other concurrent creation must fail with COMMISSION_RULE_OVERLAP");
        } finally {
            executor.shutdownNow();
        }

        Integer activeRules = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM commission_rules WHERE workspace_id = ? AND offer_id = ? AND status = 'ACTIVE'",
                Integer.class, workspace.getId(), offer.getId());
        assertEquals(1, activeRules);
    }

    private Object createConcurrently(
            CountDownLatch ready,
            CountDownLatch start,
            UUID workspaceId,
            UUID ownerId,
            UUID offerId,
            CommissionRuleCommand command
    ) throws InterruptedException {
        ready.countDown();
        start.await(10, TimeUnit.SECONDS);
        try {
            return ruleService.createRule(workspaceId, ownerId, offerId, command);
        } catch (CommissionRuleOverlapException exception) {
            return exception;
        }
    }
}
