package com.affiliateos.backend.audit.application;

import com.affiliateos.backend.audit.domain.AuditLog;
import com.affiliateos.backend.audit.infrastructure.AuditLogRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class AuditFailureAuditPostgresIntegrationTests {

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
    private AuditLogService auditLogService;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldPersistFailureAndDeniedRecordsInIndependentTransactions() {
        Workspace workspace = createWorkspace("audit-failure");
        UserAccount actor = createActiveUser("audit-failure");

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID successId = transaction.execute(status -> {
            UUID id = auditLogService.recordSuccess(
                    actor.getId(),
                    workspace.getId(),
                    "TEST_SUCCESS_ACTION",
                    "TEST",
                    "res-1",
                    Map.of("targetUserId", actor.getId().toString())
            ).getId();
            status.setRollbackOnly();
            return id;
        });

        UUID failureId = transaction.execute(status -> {
            AuditLog failure = auditLogService.recordFailure(
                    actor.getId(),
                    workspace.getId(),
                    "LOGIN_FAILED",
                    "USER",
                    actor.getId().toString(),
                    Map.of("reasonCode", "BAD_PASSWORD"),
                    new AuditContext(
                            AuditContext.ACTOR_USER,
                            null,
                            "corr-failure",
                            "203.0.113.10",
                            "test-agent/1.0"
                    )
            );
            status.setRollbackOnly();
            return failure.getId();
        });

        UUID deniedId = transaction.execute(status -> {
            AuditLog denied = auditLogService.recordDenied(
                    null,
                    workspace.getId(),
                    "WORKSPACE_ACCESS_DENIED",
                    "AUDIT_LOG",
                    null,
                    Map.of(),
                    AuditContext.system("corr-denied")
            );
            status.setRollbackOnly();
            return denied.getId();
        });

        // success audit rolled back with the business transaction
        assertTrue(auditLogRepository.findById(successId).isEmpty());
        // failure/denied audits survive because they use REQUIRES_NEW
        AuditLog failure = auditLogRepository.findById(failureId).orElseThrow();
        assertEquals("FAILURE", failure.getOutcome());
        assertEquals("USER", failure.getActorType());
        assertEquals("corr-failure", failure.getCorrelationId());
        assertEquals("203.0.113.10", failure.getIpAddress());
        assertEquals("test-agent/1.0", failure.getUserAgent());
        assertEquals(Map.of("reasonCode", "BAD_PASSWORD"), failure.getMetadata());

        AuditLog denied = auditLogRepository.findById(deniedId).orElseThrow();
        assertEquals("DENIED", denied.getOutcome());
        assertEquals("SYSTEM", denied.getActorType());
        assertEquals("corr-denied", denied.getCorrelationId());
        assertNull(denied.getActorUserId());
        assertNull(denied.getIpAddress());
    }

    @Test
    void shouldPersistAgentContextAndBackfillActorType() {
        Workspace workspace = createWorkspace("audit-agent");
        UUID agentRunId = UUID.randomUUID();

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID id = transaction.execute(status -> auditLogService.recordFailure(
                null,
                workspace.getId(),
                "AGENT_APPROVAL_REJECTED",
                "AGENT_TASK",
                "task-1",
                Map.of("agentId", "agent-1"),
                new AuditContext(
                        AuditContext.ACTOR_AGENT,
                        agentRunId,
                        "corr-agent",
                        "198.51.100.7",
                        "agent-runtime"
                )
        ).getId());

        Map<String, Object> row = jdbcTemplate.queryForMap(
                """
                SELECT actor_type, agent_run_id::text AS agent_run_id, correlation_id,
                       outcome, host(ip_address) AS ip_address, user_agent
                FROM audit_logs WHERE id = ?
                """,
                id
        );
        assertEquals("AGENT", row.get("actor_type"));
        assertEquals(agentRunId.toString(), row.get("agent_run_id"));
        assertEquals("corr-agent", row.get("correlation_id"));
        assertEquals("FAILURE", row.get("outcome"));
        assertEquals("198.51.100.7", row.get("ip_address"));
        assertEquals("agent-runtime", row.get("user_agent"));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM audit_logs WHERE id = ? AND actor_type = 'USER'",
                id
        ));
    }

    @Test
    void shouldRejectSensitiveAndOversizedMetadataAtTheServiceBoundary() {
        Workspace workspace = createWorkspace("audit-metadata");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThrows(
                IllegalArgumentException.class,
                () -> transaction.execute(status -> auditLogService.recordSuccess(
                        null,
                        workspace.getId(),
                        "TEST_SENSITIVE",
                        "TEST",
                        "res-1",
                        Map.of("accessToken", "secret-value")
                ))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> transaction.execute(status -> auditLogService.recordSuccess(
                        null,
                        workspace.getId(),
                        "TEST_OVERSIZE",
                        "TEST",
                        "res-1",
                        oversizedMetadata()
                ))
        );
        assertEquals(0, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action IN ('TEST_SENSITIVE', 'TEST_OVERSIZE')",
                workspace.getId()
        ));
    }

    private Map<String, Object> oversizedMetadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        for (int i = 0; i < 20; i++) {
            metadata.put("field" + i, "v".repeat(480));
        }
        return metadata;
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace(
                        "AUDIT " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "AUDIT " + prefix,
                "test-password-hash"
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }
}
