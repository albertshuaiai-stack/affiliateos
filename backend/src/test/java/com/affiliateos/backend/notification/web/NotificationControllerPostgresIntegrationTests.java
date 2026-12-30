package com.affiliateos.backend.notification.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.notification.application.NotificationCommand;
import com.affiliateos.backend.notification.application.NotificationResult;
import com.affiliateos.backend.notification.application.NotificationService;
import com.affiliateos.backend.notification.application.NotificationValidationException;
import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationSeverity;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class NotificationControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/notifications";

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
    private NotificationService notificationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void shouldListOwnNotificationsOnlyAndFilter() throws Exception {
        Workspace workspace = createWorkspace("notif-list");
        UserAccount owner = createActiveUser("notif-list-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("notif-list-member");
        createMembership(member, workspace, "MEMBER");
        Workspace otherWorkspace = createWorkspace("notif-list-other");
        UserAccount otherOwner = createActiveUser("notif-list-other-owner");
        createMembership(otherOwner, otherWorkspace, "OWNER");

        UUID first = createInvitationNotification(
                workspace.getId(), member.getId(), workspace.getName(), "list-1");
        createInvitationNotification(
                workspace.getId(), member.getId(), workspace.getName(), "list-2");
        UUID usage = createQuotaExceededNotification(
                workspace.getId(), member.getId(), workspace.getName(),
                "70", "50", "MONTHLY_EMAILS", "2026-12");
        createInvitationNotification(
                workspace.getId(), owner.getId(), workspace.getName(), "list-owner");

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.content.length()").value(3));

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("category", "USAGE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(usage.toString()))
                .andExpect(jsonPath("$.content[0].severity").value("CRITICAL"))
                .andExpect(jsonPath("$.content[0].eventType").value("USAGE_QUOTA_EXCEEDED"));

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("workspaceId", workspace.getId().toString())
                        .param("status", "UNREAD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("workspaceId", otherWorkspace.getId().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get(BASE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertNotNull(first);
    }

    @Test
    void shouldReadArchiveAndValidateStateTransitions() throws Exception {
        Workspace workspace = createWorkspace("notif-state");
        UserAccount owner = createActiveUser("notif-state-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("notif-state-member");
        createMembership(member, workspace, "MEMBER");

        UUID notificationId = createInvitationNotification(
                workspace.getId(), member.getId(), workspace.getName(), "state-1");
        UUID ownersNotification = createInvitationNotification(
                workspace.getId(), owner.getId(), workspace.getName(), "state-owner");

        mockMvc.perform(get(BASE + "/{id}", notificationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(notificationId.toString()))
                .andExpect(jsonPath("$.status").value("UNREAD"))
                .andExpect(jsonPath("$.category").value("WORKSPACE"))
                .andExpect(jsonPath("$.inAppVisible").value(true))
                .andExpect(jsonPath("$.title").value("Workspace invitation accepted"))
                .andExpect(jsonPath("$.body")
                        .value("You have joined workspace " + workspace.getName() + "."));

        mockMvc.perform(get(BASE + "/{id}", ownersNotification)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/{id}", UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));

        mockMvc.perform(post(BASE + "/{id}/read", notificationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("READ"))
                .andExpect(jsonPath("$.readAt").isNotEmpty());

        mockMvc.perform(post(BASE + "/{id}/read", notificationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ"));

        mockMvc.perform(post(BASE + "/{id}/archive", notificationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.archivedAt").isNotEmpty());

        mockMvc.perform(post(BASE + "/{id}/archive", notificationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        mockMvc.perform(post(BASE + "/{id}/read", notificationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_NOTIFICATION_STATE"));

        createInvitationNotification(
                workspace.getId(), member.getId(), workspace.getName(), "state-2");
        createInvitationNotification(
                workspace.getId(), member.getId(), workspace.getName(), "state-3");

        mockMvc.perform(post(BASE + "/read-all")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.updated").value(2));

        mockMvc.perform(post(BASE + "/read-all")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workspaceId\":\"" + workspace.getId() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(0));

        mockMvc.perform(post(BASE + "/read-all")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(1));
    }

    @Test
    void shouldResolvePreferencesAndEnforceCriticalCategories() throws Exception {
        Workspace workspace = createWorkspace("notif-pref");
        UserAccount owner = createActiveUser("notif-pref-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("notif-pref-member");
        createMembership(member, workspace, "MEMBER");
        Workspace otherWorkspace = createWorkspace("notif-pref-other");
        UserAccount otherOwner = createActiveUser("notif-pref-other-owner");
        createMembership(otherOwner, otherWorkspace, "OWNER");

        mockMvc.perform(get(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[?(@.category == 'MARKETING')].inAppEnabled")
                        .value(false))
                .andExpect(jsonPath("$[?(@.category == 'MARKETING')].source")
                        .value("DEFAULT"))
                .andExpect(jsonPath("$[?(@.category == 'SECURITY')].critical")
                        .value(true))
                .andExpect(jsonPath("$[?(@.category == 'SECURITY')].inAppEnabled")
                        .value(true));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"USAGE\",\"emailEnabled\":false,\"inAppEnabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("USAGE"))
                .andExpect(jsonPath("$.source").value("GLOBAL"))
                .andExpect(jsonPath("$.emailEnabled").value(false))
                .andExpect(jsonPath("$.inAppEnabled").value(false));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workspaceId\":\"" + workspace.getId()
                                + "\",\"category\":\"USAGE\",\"emailEnabled\":true,\"inAppEnabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("WORKSPACE"))
                .andExpect(jsonPath("$.inAppEnabled").value(true));

        mockMvc.perform(get(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("workspaceId", workspace.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.category == 'USAGE')].source")
                        .value("WORKSPACE"))
                .andExpect(jsonPath("$[?(@.category == 'USAGE')].inAppEnabled")
                        .value(true));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"SECURITY\",\"emailEnabled\":false,\"inAppEnabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.critical").value(true))
                .andExpect(jsonPath("$.emailEnabled").value(true))
                .andExpect(jsonPath("$.inAppEnabled").value(true));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"MARKETING\",\"emailEnabled\":true,\"inAppEnabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppEnabled").value(true));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workspaceId\":\"" + otherWorkspace.getId()
                                + "\",\"category\":\"USAGE\",\"emailEnabled\":true,\"inAppEnabled\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"BOGUS\",\"emailEnabled\":true,\"inAppEnabled\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"USAGE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // USAGE preferences (global and workspace override) are disabled; the
        // non-critical warning is hidden, the critical exceeded notification is
        // still delivered to the inbox.
        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"USAGE\",\"emailEnabled\":false,\"inAppEnabled\":false}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(BASE + "/preferences")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workspaceId\":\"" + workspace.getId()
                                + "\",\"category\":\"USAGE\",\"emailEnabled\":false,\"inAppEnabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppEnabled").value(false));
        createUsageWarningNotification(
                workspace.getId(), member.getId(), workspace.getName(), "pref-1");
        UUID critical = createQuotaExceededNotification(
                workspace.getId(), member.getId(), workspace.getName(),
                "70", "50", "MONTHLY_EMAILS", "2026-12");

        String list = mockMvc.perform(get(BASE)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("workspaceId", workspace.getId().toString())
                        .param("category", "USAGE"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(list.contains(critical.toString()));
        assertFalse(list.contains("USAGE_QUOTA_WARNING"));
    }

    @Test
    void createShouldValidateDeduplicateAndRequireTransaction() {
        Workspace workspace = createWorkspace("notif-create");
        UserAccount member = createActiveUser("notif-create-member");
        createMembership(member, workspace, "MEMBER");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        NotificationResult first = transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", workspace.getName()),
                        "dedup-1"
                )));
        assertNotNull(first);
        assertTrue(first.created());

        NotificationResult duplicate = transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", workspace.getName()),
                        "dedup-1"
                )));
        assertNotNull(duplicate);
        assertFalse(duplicate.created());
        assertEquals(first.notificationId(), duplicate.notificationId());

        assertThrows(NotificationValidationException.class, () -> transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.USAGE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", "x"),
                        "bad-category"
                ))));
        assertThrows(NotificationValidationException.class, () -> transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "UNKNOWN_TEMPLATE",
                        Map.of(),
                        "bad-template"
                ))));
        assertThrows(NotificationValidationException.class, () -> transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of(),
                        "missing-variable"
                ))));
        Map<String, Object> unknownVariable = new LinkedHashMap<>();
        unknownVariable.put("workspaceName", "x");
        unknownVariable.put("other", "y");
        assertThrows(NotificationValidationException.class, () -> transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        unknownVariable,
                        "unknown-variable"
                ))));
        assertThrows(NotificationValidationException.class, () -> transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        UUID.randomUUID(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", "x"),
                        "inactive-recipient"
                ))));
        assertThrows(NotificationValidationException.class, () -> transaction.execute(status ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", "x"),
                        "bad key!"
                ))));

        assertThrows(IllegalTransactionStateException.class, () ->
                notificationService.create(command(
                        workspace.getId(),
                        member.getId(),
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", "x"),
                        "no-transaction"
                )));

        assertEquals(1, count(
                "SELECT COUNT(*) FROM notifications WHERE workspace_id = ? AND recipient_user_id = ?",
                workspace.getId(),
                member.getId()
        ));
    }

    private NotificationCommand command(
            UUID workspaceId,
            UUID recipientUserId,
            NotificationCategory category,
            String templateCode,
            Map<String, Object> variables,
            String dedupKey
    ) {
        return new NotificationCommand(
                workspaceId,
                recipientUserId,
                category,
                templateCode,
                null,
                null,
                variables,
                dedupKey
        );
    }

    private UUID createInvitationNotification(
            UUID workspaceId,
            UUID recipientUserId,
            String workspaceName,
            String dedupKey
    ) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        NotificationResult result = transaction.execute(status ->
                notificationService.create(command(
                        workspaceId,
                        recipientUserId,
                        NotificationCategory.WORKSPACE,
                        "INVITATION_ACCEPTED",
                        Map.of("workspaceName", workspaceName),
                        dedupKey
                )));
        assertNotNull(result);
        return result.notificationId();
    }

    private UUID createUsageWarningNotification(
            UUID workspaceId,
            UUID recipientUserId,
            String workspaceName,
            String dedupKey
    ) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("workspaceName", workspaceName);
        variables.put("observed", "40");
        variables.put("limit", "50");
        variables.put("metric", "MONTHLY_EMAILS");
        variables.put("period", "2026-12");
        variables.put("threshold", "80");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        NotificationResult result = transaction.execute(status ->
                notificationService.create(command(
                        workspaceId,
                        recipientUserId,
                        NotificationCategory.USAGE,
                        "USAGE_QUOTA_WARNING",
                        variables,
                        dedupKey
                )));
        assertNotNull(result);
        return result.notificationId();
    }

    private UUID createQuotaExceededNotification(
            UUID workspaceId,
            UUID recipientUserId,
            String workspaceName,
            String observed,
            String limit,
            String metric,
            String period
    ) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("workspaceName", workspaceName);
        variables.put("observed", observed);
        variables.put("limit", limit);
        variables.put("metric", metric);
        variables.put("period", period);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        NotificationResult result = transaction.execute(status ->
                notificationService.create(command(
                        workspaceId,
                        recipientUserId,
                        NotificationCategory.USAGE,
                        "USAGE_QUOTA_EXCEEDED",
                        variables,
                        "exceeded-" + metric + "-" + period
                )));
        assertNotNull(result);
        return result.notificationId();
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
                        "NOTIF " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "NOTIF " + prefix,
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
                Path directory = Files.createTempDirectory("affiliateos-notification-http-jwt-");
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
