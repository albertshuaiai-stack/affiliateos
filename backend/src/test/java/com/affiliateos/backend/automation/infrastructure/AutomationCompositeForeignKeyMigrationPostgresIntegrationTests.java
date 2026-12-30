package com.affiliateos.backend.automation.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AutomationCompositeForeignKeyMigrationPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_migration")
                    .withUsername("affiliateos_migration")
                    .withPassword("affiliateos_migration")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @Test
    void v16UpgradesExistingV14DataAndEnforcesCompositeTenantInvariant() {
        String url = POSTGRES.getJdbcUrl();
        String user = POSTGRES.getUsername();
        String password = POSTGRES.getPassword();

        Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("14")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        UUID workspaceA = UUID.randomUUID();
        UUID workspaceB = UUID.randomUUID();
        jdbc.update("INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?)",
                workspaceA, "Migration workspace A", "migration-a-" + workspaceA);
        jdbc.update("INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?)",
                workspaceB, "Migration workspace B", "migration-b-" + workspaceB);

        UUID jobA = jdbc.queryForObject("""
                INSERT INTO scheduled_jobs (workspace_id, task_key, task_type, job_kind, cron_expression, timezone)
                VALUES (?, 'sys.migration.test', 'test.migration', 'CRON', '0 0 * * * *', 'UTC')
                RETURNING id
                """, UUID.class, workspaceA);
        UUID runA = jdbc.queryForObject("""
                INSERT INTO task_runs (workspace_id, scheduled_job_id, task_type, trigger)
                VALUES (?, ?, 'test.migration', 'SCHEDULE')
                RETURNING id
                """, UUID.class, workspaceA, jobA);

        Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("16")
                .load()
                .migrate();

        assertEquals(1, count(jdbc, """
                SELECT COUNT(*) FROM pg_constraint
                WHERE conname = 'uk_scheduled_jobs_id_workspace' AND contype = 'u'
                """));
        assertEquals(1, count(jdbc, """
                SELECT COUNT(*) FROM pg_constraint
                WHERE conname = 'uk_task_runs_id_workspace' AND contype = 'u'
                """));
        String fkDefinition = jdbc.queryForObject("""
                SELECT pg_get_constraintdef(oid) FROM pg_constraint
                WHERE conname = 'fk_task_runs_scheduled_job_workspace' AND contype = 'f'
                """, String.class);
        assertNotNull(fkDefinition);
        assertTrue(fkDefinition.contains(
                "FOREIGN KEY (scheduled_job_id, workspace_id) REFERENCES scheduled_jobs(id, workspace_id)"),
                fkDefinition);
        assertTrue(fkDefinition.contains("ON DELETE SET NULL (scheduled_job_id)"), fkDefinition);
        assertEquals(0, count(jdbc, """
                SELECT COUNT(*) FROM pg_constraint
                WHERE conrelid = 'task_runs'::regclass AND contype = 'f'
                  AND confrelid = 'scheduled_jobs'::regclass
                  AND array_length(conkey, 1) = 1
                """));

        // Existing rows survive the upgrade.
        assertEquals(jobA, jdbc.queryForObject(
                "SELECT scheduled_job_id FROM task_runs WHERE id = ?", UUID.class, runA));

        // Negative: a task run cannot reference a scheduled job of another workspace.
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                INSERT INTO task_runs (workspace_id, scheduled_job_id, task_type, trigger)
                VALUES (?, ?, 'test.migration', 'SCHEDULE')
                """, workspaceB, jobA));

        // Deleting the job nulls only scheduled_job_id (column-list SET NULL); workspace_id stays intact.
        jdbc.update("DELETE FROM scheduled_jobs WHERE id = ?", jobA);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT workspace_id, scheduled_job_id FROM task_runs WHERE id = ?", runA);
        assertEquals(workspaceA, row.get("workspace_id"));
        assertNull(row.get("scheduled_job_id"));
    }

    private static int count(JdbcTemplate jdbc, String sql) {
        Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }
}
