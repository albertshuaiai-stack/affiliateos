package com.affiliateos.backend.audit.infrastructure;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.audit.domain.AuditLog;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Testcontainers
class AuditLogPostgresIntegrationTests {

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
    private AuditLogRepository auditLogRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void shouldPersistSuccessfulAuditLogAndJsonMetadata() {
        String suffix = UUID.randomUUID().toString();

        UserAccount actor = new UserAccount(
                "audit-" + suffix + "@example.com",
                "Audit Actor",
                "test-password-hash"
        );
        actor.markEmailVerified();
        actor = userAccountRepository.save(actor);

        Workspace workspace = workspaceRepository.save(
                new Workspace("Audit Workspace " + suffix, "audit-" + suffix)
        );

        UUID actorUserId = actor.getId();
        UUID workspaceId = workspace.getId();

        Map<String, Object> metadata = Map.of(
                "targetUserId", UUID.randomUUID().toString(),
                "roleChanges", List.of("MEMBER", "ADMIN"),
                "details", Map.of(
                        "source", "workspace-membership",
                        "count", 2
                )
        );

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        UUID auditLogId = transaction.execute(status ->
                auditLogService.recordSuccess(
                        actorUserId,
                        workspaceId,
                        "MEMBERSHIP_ROLE_UPDATED",
                        "WORKSPACE_MEMBERSHIP",
                        UUID.randomUUID().toString(),
                        metadata
                ).getId()
        );

        assertNotNull(auditLogId);

        AuditLog persisted = auditLogRepository.findById(auditLogId)
                .orElseThrow();

        assertEquals(actorUserId, persisted.getActorUserId());
        assertEquals(workspaceId, persisted.getWorkspaceId());
        assertEquals("MEMBERSHIP_ROLE_UPDATED", persisted.getAction());
        assertEquals("WORKSPACE_MEMBERSHIP", persisted.getResourceType());
        assertEquals("SUCCESS", persisted.getOutcome());
        assertEquals(metadata, persisted.getMetadata());
        assertNotNull(persisted.getCreatedAt());
    }

    @Test
    void shouldRequireAnExistingTransaction() {
        assertThrows(
                IllegalTransactionStateException.class,
                () -> auditLogService.recordSuccess(
                        null,
                        null,
                        "MEMBERSHIP_REMOVED",
                        "WORKSPACE_MEMBERSHIP",
                        UUID.randomUUID().toString(),
                        Map.of()
                )
        );
    }

    @Test
    void shouldRollbackAuditLogWithBusinessTransaction() {
        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        UUID auditLogId = transaction.execute(status -> {
            AuditLog auditLog = auditLogService.recordSuccess(
                    null,
                    null,
                    "MEMBERSHIP_SUSPENDED",
                    "WORKSPACE_MEMBERSHIP",
                    UUID.randomUUID().toString(),
                    Map.of("reason", "test")
            );

            status.setRollbackOnly();
            return auditLog.getId();
        });

        assertNotNull(auditLogId);
        assertFalse(auditLogRepository.existsById(auditLogId));
    }

    @Test
    void shouldRejectMutableNumberInMetadata() {
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        null,
                        null,
                        "MEMBERSHIP_INVITED",
                        "WORKSPACE_MEMBERSHIP",
                        UUID.randomUUID().toString(),
                        Map.of("counter", new AtomicInteger(1))
                )
        );
    }

    @Test
    void shouldKeepMetadataReadOnly() {
        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        UUID auditLogId = transaction.execute(status ->
                auditLogService.recordSuccess(
                        null,
                        null,
                        "MEMBERSHIP_INVITED",
                        "WORKSPACE_MEMBERSHIP",
                        UUID.randomUUID().toString(),
                        Map.of(
                                "invitationType", "existing-user",
                                "details", Map.of("source", "membership", "count", 1),
                                "roleChanges", List.of("MEMBER", "ADMIN")
                        )
                ).getId()
        );

        AuditLog persisted = auditLogRepository.findById(auditLogId)
                .orElseThrow();

        assertThrows(
                UnsupportedOperationException.class,
                () -> persisted.getMetadata().put("unexpected", "value")
        );

        assertTrue(persisted.getMetadata().containsKey("invitationType"));

        assertThrows(
                UnsupportedOperationException.class,
                () -> ((Map<String, Object>) persisted.getMetadata().get("details"))
                        .put("unexpected", "value")
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> ((List<String>) persisted.getMetadata().get("roleChanges"))
                        .add("OWNER")
        );
    }
}
