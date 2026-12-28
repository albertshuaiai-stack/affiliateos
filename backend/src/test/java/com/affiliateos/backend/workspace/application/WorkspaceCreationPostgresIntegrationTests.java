package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Q-12: workspace slug behaviour. Slugs carry an 8-hex random suffix, so
 * creating two workspaces with the SAME NAME concurrently succeeds twice
 * with distinct slugs; the database unique constraint on workspaces.slug is
 * the last-resort backstop against a real slug collision.
 */
@SpringBootTest
@Testcontainers
class WorkspaceCreationPostgresIntegrationTests {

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
    private WorkspaceCreationService creationService;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldCreateSameNamedWorkspacesConcurrentlyWithDistinctSlugs()
            throws Exception {
        UserAccount owner = createActiveUser("owner");
        String name = "Concurrent Same Name";

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Workspace> first = executor.submit(() -> {
                ready.countDown();
                start.await();
                return creationService.createWorkspace(owner.getId(), name);
            });
            Future<Workspace> second = executor.submit(() -> {
                ready.countDown();
                start.await();
                return creationService.createWorkspace(owner.getId(), name);
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            Workspace createdA = first.get(20, TimeUnit.SECONDS);
            Workspace createdB = second.get(20, TimeUnit.SECONDS);

            assertNotNull(createdA.getId());
            assertNotNull(createdB.getId());
            assertNotEquals(createdA.getId(), createdB.getId());
            assertNotEquals(createdA.getSlug(), createdB.getSlug());
            assertTrue(createdA.getSlug().matches("concurrent-same-name-[0-9a-f]{8}"));
            assertTrue(createdB.getSlug().matches("concurrent-same-name-[0-9a-f]{8}"));
            assertEquals(name, createdA.getName());
            assertEquals(name, createdB.getName());

            for (Workspace created : List.of(createdA, createdB)) {
                assertEquals(1, count(
                        "SELECT COUNT(*) FROM workspaces WHERE slug = ?",
                        created.getSlug()
                ));
                assertEquals(1, count("""
                        SELECT COUNT(*)
                        FROM workspace_memberships m
                        JOIN membership_roles mr ON mr.membership_id = m.id
                        JOIN roles r ON r.id = mr.role_id
                        WHERE m.workspace_id = ?
                          AND m.user_id = ?
                          AND m.status = 'ACTIVE'
                          AND r.code = 'OWNER'
                        """,
                        created.getId(),
                        owner.getId()
                ));
            }

            assertEquals(2, count(
                    "SELECT COUNT(*) FROM workspaces WHERE name = ?",
                    name
            ));
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void shouldEnforceWorkspaceSlugUniquenessAtDatabaseLevel() {
        String slug = "slug-unique-" + UUID.randomUUID().toString().substring(0, 8);
        workspaceRepository.saveAndFlush(new Workspace("First " + slug, slug));

        DataIntegrityViolationException exception = assertThrows(
                DataIntegrityViolationException.class,
                () -> workspaceRepository.saveAndFlush(
                        new Workspace("Second " + slug, slug)
                )
        );

        boolean mentionsConstraint = false;
        for (Throwable current = exception;
             current != null;
             current = current.getCause()) {
            if (current.getMessage() != null
                    && current.getMessage().contains("uk_workspaces_slug")) {
                mentionsConstraint = true;
                break;
            }
        }
        assertTrue(mentionsConstraint, "Expected uk_workspaces_slug in exception chain");
        assertEquals(1, count(
                "SELECT COUNT(*) FROM workspaces WHERE slug = ?",
                slug
        ));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Creation " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }
}
