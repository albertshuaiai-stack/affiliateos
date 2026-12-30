package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.domain.MisfirePolicy;
import com.affiliateos.backend.automation.domain.ScheduledJob;
import com.affiliateos.backend.automation.domain.TaskRun;
import com.affiliateos.backend.automation.domain.TaskTrigger;
import com.affiliateos.backend.automation.infrastructure.ScheduledJobRepository;
import com.affiliateos.backend.automation.infrastructure.TaskRunRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class AutomationReadApiPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String TASK_RUNS = "/api/v1/workspaces/{workspaceId}/task-runs";
    private static final String TASK_RUN = TASK_RUNS + "/{taskRunId}";
    private static final String SCHEDULED_JOBS = "/api/v1/workspaces/{workspaceId}/scheduled-jobs";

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

        TestJwtKeys keys = TestJwtKeysHolder.INSTANCE;
        registry.add("affiliateos.security.jwt.private-key-path", () -> keys.privateKeyPath().toString());
        registry.add("affiliateos.security.jwt.public-key-path", () -> keys.publicKeyPath().toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private TaskRunRepository taskRunRepository;

    @Autowired
    private ScheduledJobRepository scheduledJobRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void shouldListAndReadTaskRunsWithFiltersAndNoStore() throws Exception {
        Workspace workspace = createWorkspace("automation-runs");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UserAccount outsider = createActiveUser("outsider");

        Instant now = Instant.now();
        TaskRun succeeded = taskRunRepository.saveAndFlush(TaskRun.createScheduled(
                workspace.getId(), null, "commission.sync_conversions", TaskTrigger.MANUAL, 3, "m:s1", now));
        succeeded.markSucceeded(Map.of("count", 2), now.plusSeconds(1));
        taskRunRepository.saveAndFlush(succeeded);

        TaskRun failed = taskRunRepository.saveAndFlush(TaskRun.createScheduled(
                workspace.getId(), null, "test.flaky", TaskTrigger.SCHEDULE, 3, "m:f1", now));
        failed.markClaimed("worker-1", now, Duration.ofSeconds(60), now.plusSeconds(30));
        failed.markRetry("PROVIDER_ERROR", "provider unavailable", now.plusSeconds(5));
        taskRunRepository.saveAndFlush(failed);

        TaskRun dead = taskRunRepository.saveAndFlush(TaskRun.createScheduled(
                workspace.getId(), null, "test.invalid", TaskTrigger.SYSTEM, 3, "m:d1", now));
        dead.markClaimed("worker-1", now, Duration.ofSeconds(60), now.plusSeconds(30));
        dead.markDead("VALIDATION_ERROR", "input is invalid", now);
        taskRunRepository.saveAndFlush(dead);

        mockMvc.perform(get(TASK_RUNS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content[0].id").exists())
                .andExpect(jsonPath("$.content[0].taskType").exists())
                .andExpect(jsonPath("$.content[0].trigger").exists())
                .andExpect(jsonPath("$.content[0].status").exists())
                .andExpect(jsonPath("$.content[0].attempts").exists())
                .andExpect(jsonPath("$.content[0].maxAttempts").exists());

        mockMvc.perform(get(TASK_RUNS + "?taskType=test.flaky", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(failed.getId().toString()))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].errorCode").value("PROVIDER_ERROR"))
                .andExpect(jsonPath("$.content[0].attempts").value(1))
                .andExpect(jsonPath("$.content[0].maxAttempts").value(3))
                .andExpect(jsonPath("$.content[0].startedAt").exists())
                .andExpect(jsonPath("$.content[0].finishedAt").doesNotExist());
        mockMvc.perform(get(TASK_RUNS + "?status=DEAD", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].errorCode").value("VALIDATION_ERROR"));
        mockMvc.perform(get(TASK_RUNS + "?trigger=SCHEDULE", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(TASK_RUNS + "?createdFrom=" + java.time.LocalDate.now(java.time.ZoneOffset.UTC)
                        + "&createdTo=" + java.time.LocalDate.now(java.time.ZoneOffset.UTC), workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(get(TASK_RUNS + "?createdFrom=" + java.time.LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1),
                        workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(TASK_RUNS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(TASK_RUNS + "?trigger=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(TASK_RUNS + "?createdFrom=2026-13-01", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(TASK_RUNS + "?page=-1", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(TASK_RUNS + "?size=101", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(TASK_RUN, workspace.getId(), failed.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorCode").value("PROVIDER_ERROR"))
                .andExpect(jsonPath("$.errorSummary").value("provider unavailable"))
                .andExpect(jsonPath("$.availableAt").exists())
                .andExpect(jsonPath("$.deadlineAt").exists());
        mockMvc.perform(get(TASK_RUN, workspace.getId(), succeeded.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.errorCode").doesNotExist())
                .andExpect(jsonPath("$.outputSummary.count").value(2));
        mockMvc.perform(get(TASK_RUN, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_RUN_NOT_FOUND"));
        mockMvc.perform(get(TASK_RUNS, workspace.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(TASK_RUNS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldListScheduledJobsAndIsolateAcrossWorkspaces() throws Exception {
        Workspace workspace = createWorkspace("automation-jobs");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        Workspace otherWorkspace = createWorkspace("automation-other");
        UserAccount otherOwner = createActiveUser("other-owner");
        createMembership(otherOwner, otherWorkspace, "OWNER");

        Instant now = Instant.now();
        ScheduledJob cron = scheduledJobRepository.saveAndFlush(ScheduledJob.createCron(
                workspace.getId(), "sys.commission.sync_conversions", "commission.sync_conversions",
                Map.of("dateFrom", "2026-01-01"), "0 0 * * * *", "UTC", MisfirePolicy.SKIP, 1,
                now.plus(Duration.ofHours(1)), null));
        scheduledJobRepository.saveAndFlush(ScheduledJob.createOneOff(
                workspace.getId(), "sys.one_off.test", "test.success", Map.of(),
                now.plus(Duration.ofHours(2)), null));

        mockMvc.perform(get(SCHEDULED_JOBS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(cron.getId().toString()))
                .andExpect(jsonPath("$.content[0].taskKey").value("sys.commission.sync_conversions"))
                .andExpect(jsonPath("$.content[0].taskType").value("commission.sync_conversions"))
                .andExpect(jsonPath("$.content[0].jobKind").value("CRON"))
                .andExpect(jsonPath("$.content[0].cronExpression").value("0 0 * * * *"))
                .andExpect(jsonPath("$.content[0].timezone").value("UTC"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].nextRunAt").exists())
                .andExpect(jsonPath("$.content[0].taskConfig").doesNotExist())
                .andExpect(jsonPath("$.content[1].jobKind").value("ONE_OFF"));
        mockMvc.perform(get(SCHEDULED_JOBS + "?taskType=test.success", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(SCHEDULED_JOBS + "?status=ACTIVE", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(SCHEDULED_JOBS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(SCHEDULED_JOBS + "?page=-1", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(SCHEDULED_JOBS, workspace.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(SCHEDULED_JOBS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        TaskRun run = taskRunRepository.saveAndFlush(TaskRun.createScheduled(
                workspace.getId(), cron.getId(), "commission.sync_conversions", TaskTrigger.SCHEDULE, 3,
                "idem-" + UUID.randomUUID(), now));
        mockMvc.perform(get(TASK_RUN, otherWorkspace.getId(), run.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_RUN_NOT_FOUND"));
        mockMvc.perform(get(TASK_RUNS, otherWorkspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isForbidden());
    }

    private String bearerToken(UserAccount user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
                .claim("email", user.getEmail())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .type("JWT")
                .keyId(TEST_JWT_KEY_ID)
                .build();
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("HTTP " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "HTTP " + prefix,
                passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        return membershipRepository.saveAndFlush(membership);
    }

    @AfterAll
    static void deleteTemporaryJwtKeys() throws IOException {
        TestJwtKeysHolder.INSTANCE.delete();
    }

    private record TestJwtKeys(Path privateKeyPath, Path publicKeyPath) {
        private static TestJwtKeys create() {
            try {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                KeyPair keyPair = generator.generateKeyPair();
                Path directory = Files.createTempDirectory("affiliateos-automation-http-jwt-");
                Path privatePath = directory.resolve("jwt-private.pem");
                Path publicPath = directory.resolve("jwt-public.pem");
                writePem(privatePath, "PRIVATE KEY", ((RSAPrivateKey) keyPair.getPrivate()).getEncoded());
                writePem(publicPath, "PUBLIC KEY", ((RSAPublicKey) keyPair.getPublic()).getEncoded());
                return new TestJwtKeys(privatePath, publicPath);
            } catch (GeneralSecurityException | IOException exception) {
                throw new IllegalStateException("Unable to prepare integration-test JWT keys.", exception);
            }
        }

        private static void writePem(Path path, String type, byte[] encodedKey) throws IOException {
            String pem = "-----BEGIN " + type + "-----\n"
                    + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encodedKey)
                    + "\n-----END " + type + "-----\n";
            Files.writeString(path, pem);
        }

        private void delete() throws IOException {
            Files.deleteIfExists(privateKeyPath);
            Files.deleteIfExists(publicKeyPath);
            Path directory = privateKeyPath.getParent();
            if (directory != null) {
                Files.deleteIfExists(directory);
            }
        }
    }

    private static final class TestJwtKeysHolder {
        private static final TestJwtKeys INSTANCE = TestJwtKeys.create();
    }
}
