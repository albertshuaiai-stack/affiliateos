package com.affiliateos.backend.usage.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.usage.application.UsageRecordCommand;
import com.affiliateos.backend.usage.application.UsageRecordResult;
import com.affiliateos.backend.usage.application.UsageRecordService;
import com.affiliateos.backend.usage.application.UsageValidationException;
import com.affiliateos.backend.usage.domain.UsageSourceType;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.usage.quotas.MONTHLY_EMAILS=10"
})
@AutoConfigureMockMvc
@Testcontainers
class UsageControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/usage";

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
        registry.add(
                "affiliateos.security.jwt.private-key-path",
                () -> keys.privateKeyPath().toString()
        );
        registry.add(
                "affiliateos.security.jwt.public-key-path",
                () -> keys.publicKeyPath().toString()
        );
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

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

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UsageRecordService usageRecordService;

    @Test
    void shouldRecordIdempotentlyAndValidateCommands() {
        Workspace workspace = createWorkspace("usage-record");
        Instant now = Instant.now();
        UUID workspaceId = workspace.getId();

        UsageRecordResult first = usageRecordService.record(command(
                workspaceId, "MONTHLY_EMAILS", new BigDecimal("2"), "COUNT",
                now.minusSeconds(60), "idem-1", null, null
        ));
        assertTrue(first.created());

        UsageRecordResult duplicate = usageRecordService.record(command(
                workspaceId, "MONTHLY_EMAILS", new BigDecimal("2"), "COUNT",
                now.minusSeconds(60), "idem-1", null, null
        ));
        assertFalse(duplicate.created());
        assertEquals(first.usageRecordId(), duplicate.usageRecordId());

        UsageRecordResult withCost = usageRecordService.record(command(
                workspaceId, "API_REQUESTS", new BigDecimal("3"), "COUNT",
                now.minusSeconds(120), "idem-2", new BigDecimal("0.500000"), "USD"
        ));
        assertTrue(withCost.created());

        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(workspaceId, "MONTHLY_EMAILS", new BigDecimal("-1"), "COUNT",
                        now, "bad-negative", null, null)));
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(workspaceId, "monthly_emails", BigDecimal.ONE, "COUNT",
                        now, "bad-metric", null, null)));
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(workspaceId, "MONTHLY_EMAILS", BigDecimal.ONE, "COUNT",
                        now, "bad-cost", new BigDecimal("1.0"), null)));
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(workspaceId, "MONTHLY_EMAILS", BigDecimal.ONE, "COUNT",
                        now.minus(Duration.ofDays(100)), "too-old", null, null)));
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(workspaceId, "MONTHLY_EMAILS", BigDecimal.ONE, "COUNT",
                        now.plus(Duration.ofHours(1)), "future", null, null)));
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(workspaceId, "MONTHLY_EMAILS", new BigDecimal("1.1234567"), "COUNT",
                        now, "too-precise", null, null)));
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                new UsageRecordCommand(
                        workspaceId,
                        "MONTHLY_EMAILS",
                        BigDecimal.ONE,
                        "COUNT",
                        now,
                        UsageSourceType.SYSTEM,
                        null,
                        "bad-details",
                        null,
                        null,
                        null,
                        Map.of("blob", "x".repeat(9000))
                )));

        Workspace suspended = createWorkspace("usage-suspended");
        suspended.suspend();
        workspaceRepository.saveAndFlush(suspended);
        assertThrows(UsageValidationException.class, () -> usageRecordService.record(
                command(suspended.getId(), "MONTHLY_EMAILS", BigDecimal.ONE, "COUNT",
                        now, "suspended-ws", null, null)));

        assertEquals(2, count(
                "SELECT COUNT(*) FROM usage_records WHERE workspace_id = ?",
                workspaceId
        ));
    }

    @Test
    void shouldReturnUsageReportAndEnforcePermission() throws Exception {
        Workspace workspace = createWorkspace("usage-report");
        UserAccount owner = createActiveUser("usage-report-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("usage-report-admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("usage-report-member");
        createMembership(member, workspace, "MEMBER");
        UUID workspaceId = workspace.getId();

        Instant now = Instant.now();
        Instant day1 = now.minus(Duration.ofDays(1)).minusSeconds(600);
        Instant day2 = now.minus(Duration.ofHours(2));
        usageRecordService.record(command(workspaceId, "MONTHLY_EMAILS",
                new BigDecimal("4"), "COUNT", day1, "report-1", null, null));
        usageRecordService.record(command(workspaceId, "API_REQUESTS",
                new BigDecimal("3"), "COUNT", day2, "report-2", new BigDecimal("1.250000"), "USD"));
        usageRecordService.record(command(workspaceId, "API_REQUESTS",
                new BigDecimal("1"), "COUNT", day2, "report-3", new BigDecimal("0.250000"), "USD"));

        String from = day1.minusSeconds(3600).toString();
        String to = now.plusSeconds(60).toString();

        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.period.from").value(from))
                .andExpect(jsonPath("$.period.to").value(to))
                .andExpect(jsonPath("$.totals.length()").value(2))
                .andExpect(jsonPath("$.totals[0].metric").value("API_REQUESTS"))
                .andExpect(jsonPath("$.totals[0].unit").value("COUNT"))
                .andExpect(jsonPath("$.totals[0].quantity").value(4))
                .andExpect(jsonPath("$.totals[0].costAmount").value(1.5))
                .andExpect(jsonPath("$.totals[0].costCurrency").value("USD"))
                .andExpect(jsonPath("$.totals[1].metric").value("MONTHLY_EMAILS"))
                .andExpect(jsonPath("$.totals[1].quantity").value(4))
                .andExpect(jsonPath("$.totals[1].costAmount").doesNotExist())
                .andExpect(jsonPath("$.series.length()").value(2));

        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", from)
                        .param("to", to)
                        .param("metric", "API_REQUESTS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.length()").value(1))
                .andExpect(jsonPath("$.totals[0].metric").value("API_REQUESTS"))
                .andExpect(jsonPath("$.series.length()").value(1));

        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", from)
                        .param("to", to)
                        .param("granularity", "MONTH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.series.length()").value(2));

        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.length()").value(2));

        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(get(BASE, workspaceId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", from))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", now.toString())
                        .param("to", day1.minusSeconds(3600).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", now.minus(Duration.ofDays(400)).toString())
                        .param("to", now.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("from", from)
                        .param("to", to)
                        .param("granularity", "WEEK"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldCreateQuotaWarningAndExceededNotificationsForUsageReaders() {
        Workspace workspace = createWorkspace("usage-quota");
        UserAccount owner = createActiveUser("usage-quota-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("usage-quota-admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("usage-quota-member");
        createMembership(member, workspace, "MEMBER");
        UUID workspaceId = workspace.getId();
        Instant now = Instant.now();

        recordUsage(workspaceId, "5", now.minusSeconds(30), "quota-1");
        assertEquals(0, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ?",
                workspaceId
        ));

        recordUsage(workspaceId, "3", now.minusSeconds(20), "quota-2");
        assertEquals(2, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ? AND event_type = 'USAGE_QUOTA_WARNING' AND category = 'USAGE' AND severity = 'WARNING'",
                workspaceId
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ? AND recipient_user_id = ? AND event_type = 'USAGE_QUOTA_WARNING'",
                workspaceId,
                owner.getId()
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ? AND recipient_user_id = ? AND event_type = 'USAGE_QUOTA_WARNING'",
                workspaceId,
                admin.getId()
        ));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ? AND recipient_user_id = ?",
                workspaceId,
                member.getId()
        ));

        recordUsage(workspaceId, "2", now.minusSeconds(10), "quota-3");
        assertEquals(2, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ? AND event_type = 'USAGE_QUOTA_EXCEEDED' AND severity = 'CRITICAL' AND (in_app_visible = true)",
                workspaceId
        ));

        recordUsage(workspaceId, "1", now.minusSeconds(5), "quota-4");
        assertEquals(4, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ?",
                workspaceId
        ));

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT title, body, dedup_key FROM notifications
                WHERE workspace_id = ? AND event_type = 'USAGE_QUOTA_EXCEEDED'
                ORDER BY dedup_key LIMIT 1
                """,
                workspaceId
        );
        assertEquals(1, rows.size());
        assertNotNull(rows.get(0).get("body"));
        assertTrue(rows.get(0).get("body").toString().contains("10"));
        assertTrue(rows.get(0).get("dedup_key").toString()
                .contains("USAGE_QUOTA_EXCEEDED:MONTHLY_EMAILS:"));
    }

    private void recordUsage(UUID workspaceId, String quantity, Instant occurredAt, String key) {
        UsageRecordResult result = usageRecordService.record(command(
                workspaceId,
                "MONTHLY_EMAILS",
                new BigDecimal(quantity),
                "COUNT",
                occurredAt,
                key,
                null,
                null
        ));
        assertTrue(result.created());
    }

    private UsageRecordCommand command(
            UUID workspaceId,
            String metric,
            BigDecimal quantity,
            String unit,
            Instant occurredAt,
            String idempotencyKey,
            BigDecimal costAmount,
            String costCurrency
    ) {
        return new UsageRecordCommand(
                workspaceId,
                metric,
                quantity,
                unit,
                occurredAt,
                UsageSourceType.SYSTEM,
                null,
                idempotencyKey,
                costAmount,
                costCurrency,
                null,
                Map.of("source", "test")
        );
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
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .type("JWT")
                .keyId(TEST_JWT_KEY_ID)
                .build();
        return "Bearer " + jwtEncoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace(
                        "USAGE " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "USAGE " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(
            UserAccount user,
            Workspace workspace,
            String roleCode
    ) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        return membershipRepository.saveAndFlush(membership);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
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
                Path directory = Files.createTempDirectory("affiliateos-usage-http-jwt-");
                Path privatePath = directory.resolve("jwt-private.pem");
                Path publicPath = directory.resolve("jwt-public.pem");
                writePem(privatePath, "PRIVATE KEY",
                        ((RSAPrivateKey) keyPair.getPrivate()).getEncoded());
                writePem(publicPath, "PUBLIC KEY",
                        ((RSAPublicKey) keyPair.getPublic()).getEncoded());
                return new TestJwtKeys(privatePath, publicPath);
            } catch (GeneralSecurityException | IOException exception) {
                throw new IllegalStateException(
                        "Unable to prepare integration-test JWT keys.", exception);
            }
        }

        private static void writePem(Path path, String type, byte[] encodedKey)
                throws IOException {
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
