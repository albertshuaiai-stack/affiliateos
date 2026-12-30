package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.workspace.api.WorkspaceLookup;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class WorkspaceLookupPostgresIntegrationTests {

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
    private WorkspaceLookup workspaceLookup;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void findByIdAndIsActiveReflectWorkspaceStatus() {
        Workspace active = createWorkspace("lookup-active");
        WorkspaceLookup.WorkspaceSnapshot snapshot =
                workspaceLookup.findById(active.getId()).orElseThrow();
        assertEquals(active.getId(), snapshot.id());
        assertEquals(active.getSlug(), snapshot.slug());
        assertEquals(active.getName(), snapshot.name());
        assertEquals(WorkspaceLookup.WorkspaceStatus.ACTIVE, snapshot.status());
        assertNotNull(snapshot.createdAt());
        assertTrue(workspaceLookup.isActive(active.getId()));

        Workspace suspended = createWorkspace("lookup-suspended");
        suspended.suspend();
        workspaceRepository.saveAndFlush(suspended);
        assertEquals(WorkspaceLookup.WorkspaceStatus.SUSPENDED,
                workspaceLookup.findById(suspended.getId()).orElseThrow().status());
        assertFalse(workspaceLookup.isActive(suspended.getId()));

        UUID missing = UUID.randomUUID();
        assertTrue(workspaceLookup.findById(missing).isEmpty());
        assertFalse(workspaceLookup.isActive(missing));
    }

    @Test
    void findByIdAndIsActiveSupportArchivedWorkspace() {
        Workspace archived = createWorkspace("lookup-archived");
        jdbcTemplate.update("UPDATE workspaces SET status = 'ARCHIVED' WHERE id = ?", archived.getId());
        assertEquals(WorkspaceLookup.WorkspaceStatus.ARCHIVED,
                workspaceLookup.findById(archived.getId()).orElseThrow().status());
        assertFalse(workspaceLookup.isActive(archived.getId()));
    }

    @Test
    void lockForUpdateRequiresReadWriteTransactionAndLocksWorkspace() {
        Workspace workspace = createWorkspace("lookup-lock");
        assertThrows(IllegalTransactionStateException.class,
                () -> workspaceLookup.lockForUpdate(workspace.getId()));

        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        assertThrows(IllegalStateException.class, () -> readOnly.executeWithoutResult(status ->
                workspaceLookup.lockForUpdate(workspace.getId())));

        TransactionTemplate write = new TransactionTemplate(transactionManager);
        Optional<WorkspaceLookup.WorkspaceSnapshot> snapshot =
                write.execute(status -> workspaceLookup.lockForUpdate(workspace.getId()));
        assertTrue(snapshot.isPresent());
        assertEquals(WorkspaceLookup.WorkspaceStatus.ACTIVE, snapshot.get().status());
    }

    @Test
    void lockForUpdateBlocksConcurrentWriterUntilFirstTransactionCommits() throws Exception {
        Workspace workspace = createWorkspace("lookup-block");
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch acquired = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            Future<?> first = executor.submit(() -> tx.executeWithoutResult(status -> {
                workspaceLookup.lockForUpdate(workspace.getId()).orElseThrow();
                held.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting to release workspace lock");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertTrue(held.await(5, TimeUnit.SECONDS), "first writer should hold the workspace lock");
            Future<?> second = executor.submit(() -> tx.executeWithoutResult(status -> {
                workspaceLookup.lockForUpdate(workspace.getId()).orElseThrow();
                acquired.countDown();
            }));

            assertFalse(acquired.await(800, TimeUnit.MILLISECONDS),
                    "second writer must block on the workspace row lock");
            release.countDown();
            assertTrue(acquired.await(5, TimeUnit.SECONDS), "second writer should proceed after commit");
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("Lookup " + prefix, prefix + "-" + UUID.randomUUID())
        );
    }
}
