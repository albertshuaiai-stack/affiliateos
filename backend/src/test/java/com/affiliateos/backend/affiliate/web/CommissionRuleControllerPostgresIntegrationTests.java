package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.OfferStatus;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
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
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class CommissionRuleControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String OFFER_RULES = BASE + "/offers/{offerId}/commission-rules";
    private static final String RULE = BASE + "/commission-rules/{ruleId}";
    private static final String ARCHIVE = RULE + "/archive";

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
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository accountRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Test
    void shouldManageCommissionRulesEndToEndWithValidationOverlapAndAudit() throws Exception {
        Workspace workspace = createWorkspace("rule-crud");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        Offer offer = fixtureOffer(workspace, owner, "Primary offer", OfferStatus.ACTIVE);
        Offer otherOffer = fixtureOffer(workspace, owner, "Other offer", OfferStatus.ACTIVE);

        String created = mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":12.5,\"currency\":\"usd\","
                                + "\"effectiveFrom\":\"2026-01-01\",\"effectiveTo\":\"2026-06-30\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.offerId").value(offer.getId().toString()))
                .andExpect(jsonPath("$.ruleType").value("PERCENTAGE"))
                .andExpect(jsonPath("$.rate").isNumber())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.effectiveFrom").value("2026-01-01"))
                .andExpect(jsonPath("$.effectiveTo").value("2026-06-30"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.tiers.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        UUID rule1 = UUID.fromString(JsonPath.read(created, "$.id"));
        assertDecimal("12.5", "SELECT rate FROM commission_rules WHERE id = ?", rule1);
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_COMMISSION_RULE_CREATED"));
        String createdMetadata = lastAuditMetadata(workspace.getId(), "AFFILIATE_COMMISSION_RULE_CREATED");
        assertTrue(createdMetadata.contains(offer.getId().toString()));
        assertTrue(createdMetadata.contains("PERCENTAGE"));
        assertTrue(createdMetadata.contains("USD"));
        assertTrue(createdMetadata.contains("2026-01-01"));

        String second = mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":5.5,\"currency\":\"EUR\","
                                + "\"effectiveFrom\":\"2026-07-01\",\"effectiveTo\":\"2026-12-31\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.effectiveTo").value("2026-12-31"))
                .andExpect(jsonPath("$.version").value(1))
                .andReturn().getResponse().getContentAsString();
        UUID rule2 = UUID.fromString(JsonPath.read(second, "$.id"));
        assertDecimal("5.5", "SELECT rate FROM commission_rules WHERE id = ?", rule2);

        // Overlap detection (any currency, offer-scoped open-ended windows)
        mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":8,\"currency\":\"GBP\","
                                + "\"effectiveFrom\":\"2026-06-01\",\"effectiveTo\":\"2026-12-31\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_OVERLAP"));
        mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":9,\"currency\":\"USD\","
                                + "\"effectiveFrom\":\"2026-06-30\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_OVERLAP"));
        // Same dates on a different offer are allowed
        mockMvc.perform(post(OFFER_RULES, workspace.getId(), otherOffer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":15,\"currency\":\"USD\","
                                + "\"effectiveFrom\":\"2026-01-01\",\"effectiveTo\":\"2026-06-30\"}"))
                .andExpect(status().isCreated());

        // Validation failures
        String[] invalidBodies = new String[]{
                "{\"ruleType\":\"PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":0,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":100.1,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"FIXED_AMOUNT\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":0,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":1000,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"rate\":5,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"tiers\":[{\"tierOrder\":0,\"fromAmount\":0,\"toAmount\":100,\"rate\":5}]}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"tiers\":[{\"tierOrder\":1,\"fromAmount\":0,\"toAmount\":null,\"rate\":5}]}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"tiers\":[{\"tierOrder\":0,\"fromAmount\":0,\"toAmount\":100,\"rate\":5},{\"tierOrder\":1,\"fromAmount\":200,\"toAmount\":null,\"rate\":10}]}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"tiers\":[{\"tierOrder\":0,\"fromAmount\":100,\"toAmount\":100,\"rate\":5}]}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"tiers\":[{\"tierOrder\":0,\"fromAmount\":0,\"toAmount\":null,\"rate\":5},{\"tierOrder\":1,\"fromAmount\":100,\"toAmount\":200,\"rate\":10}]}",
                "{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"tiers\":[{\"tierOrder\":0,\"fromAmount\":0,\"toAmount\":null,\"rate\":101}]}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"US\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"usd1\",\"effectiveFrom\":\"2026-01-01\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\",\"effectiveTo\":\"2025-12-31\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-13-01\"}",
                "{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\"}",
                "{\"ruleType\":\"BOGUS\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"
        };
        for (String invalidBody : invalidBodies) {
            mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mockMvc.perform(post(OFFER_RULES, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));

        // Archived offer blocks new rules
        Offer archivedOffer = fixtureOffer(workspace, owner, "Archived offer", OfferStatus.ARCHIVED);
        mockMvc.perform(post(OFFER_RULES, workspace.getId(), archivedOffer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));

        // Valid TIERED rule with contiguous tiers (last tier open-ended)
        String tiered = mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2027-01-01\","
                                + "\"tiers\":[{\"tierOrder\":0,\"fromAmount\":0,\"toAmount\":1000,\"rate\":5},"
                                + "{\"tierOrder\":1,\"fromAmount\":1000,\"toAmount\":null,\"rate\":10}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rate").isEmpty())
                .andExpect(jsonPath("$.tiers.length()").value(2))
                .andExpect(jsonPath("$.tiers[0].tierOrder").value(0))
                .andExpect(jsonPath("$.tiers[0].rate").isNumber())
                .andExpect(jsonPath("$.tiers[1].tierOrder").value(1))
                .andExpect(jsonPath("$.tiers[1].toAmount").isEmpty())
                .andReturn().getResponse().getContentAsString();
        UUID ruleTiered = UUID.fromString(JsonPath.read(tiered, "$.id"));
        assertEquals(2, count("SELECT COUNT(*) FROM commission_rule_tiers WHERE rule_id = ?", ruleTiered));
        assertEquals(4, auditCount(workspace.getId(), "AFFILIATE_COMMISSION_RULE_CREATED"));

        // Queries
        mockMvc.perform(get(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.content[0].effectiveFrom").value("2027-01-01"));
        mockMvc.perform(get(OFFER_RULES + "?includeArchived=true", workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(OFFER_RULES + "?page=-1", workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(RULE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.tiers.length()").value(0));
        mockMvc.perform(get(RULE, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_NOT_FOUND"));

        // PUT full replacement (type change, same window, version bump)
        mockMvc.perform(put(RULE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":7.25,\"currency\":\"USD\","
                                + "\"effectiveFrom\":\"2026-01-01\",\"effectiveTo\":\"2026-05-31\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruleType").value("FIXED_AMOUNT"))
                .andExpect(jsonPath("$.effectiveTo").value("2026-05-31"))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.tiers.length()").value(0));
        assertDecimal("7.25", "SELECT rate FROM commission_rules WHERE id = ?", rule1);
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_COMMISSION_RULE_UPDATED"));

        // PUT replacing tiers (delete-then-insert, no stale rows)
        mockMvc.perform(put(RULE, workspace.getId(), ruleTiered)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"TIERED_PERCENTAGE\",\"currency\":\"USD\",\"effectiveFrom\":\"2027-01-01\","
                                + "\"tiers\":[{\"tierOrder\":0,\"fromAmount\":0,\"toAmount\":500,\"rate\":4},"
                                + "{\"tierOrder\":1,\"fromAmount\":500,\"toAmount\":1500,\"rate\":8},"
                                + "{\"tierOrder\":2,\"fromAmount\":1500,\"toAmount\":null,\"rate\":12}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.tiers.length()").value(3));
        assertEquals(3, count("SELECT COUNT(*) FROM commission_rule_tiers WHERE rule_id = ?", ruleTiered));
        assertEquals(2, auditCount(workspace.getId(), "AFFILIATE_COMMISSION_RULE_UPDATED"));

        // PUT conflicting window is rejected and leaves the rule untouched
        mockMvc.perform(put(RULE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":7.25,\"currency\":\"USD\","
                                + "\"effectiveFrom\":\"2026-07-15\",\"effectiveTo\":\"2026-08-15\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_OVERLAP"));
        assertEquals(2, count("SELECT version FROM commission_rules WHERE id = ?", rule1));

        // Any PUT bumps version even with identical content
        mockMvc.perform(put(RULE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":7.25,\"currency\":\"USD\","
                                + "\"effectiveFrom\":\"2026-01-01\",\"effectiveTo\":\"2026-05-31\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3));
        assertEquals(3, auditCount(workspace.getId(), "AFFILIATE_COMMISSION_RULE_UPDATED"));
        mockMvc.perform(put(RULE, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_NOT_FOUND"));

        // Archive: terminal, version unchanged, repeated archive rejected
        mockMvc.perform(post(ARCHIVE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertEquals("ARCHIVED", stringQuery("SELECT status FROM commission_rules WHERE id = ?", rule1));
        assertEquals(3, count("SELECT version FROM commission_rules WHERE id = ?", rule1));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_COMMISSION_RULE_ARCHIVED"));
        assertTrue(lastAuditMetadata(workspace.getId(), "AFFILIATE_COMMISSION_RULE_ARCHIVED")
                .contains(offer.getId().toString()));
        mockMvc.perform(post(ARCHIVE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(put(RULE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(get(RULE, workspace.getId(), rule1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        // Archived rules hidden by default; includeArchived requires manage
        mockMvc.perform(get(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(OFFER_RULES + "?includeArchived=true", workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));

        // Member cannot manage rules
        mockMvc.perform(post(OFFER_RULES, workspace.getId(), offer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2030-01-01\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(RULE, workspace.getId(), rule2)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"FIXED_AMOUNT\",\"rate\":5.5,\"currency\":\"EUR\",\"effectiveFrom\":\"2026-07-01\",\"effectiveTo\":\"2026-12-31\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(ARCHIVE, workspace.getId(), rule2)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldIsolateCommissionRulesAcrossWorkspaces() throws Exception {
        Workspace workspaceA = createWorkspace("rule-a");
        UserAccount ownerA = createActiveUser("owner-a");
        createMembership(ownerA, workspaceA, "OWNER");
        Workspace workspaceB = createWorkspace("rule-b");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(ownerB, workspaceB, "OWNER");

        Offer offerA = fixtureOffer(workspaceA, ownerA, "Offer A", OfferStatus.ACTIVE);
        String created = mockMvc.perform(post(OFFER_RULES, workspaceA.getId(), offerA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID ruleA = UUID.fromString(JsonPath.read(created, "$.id"));

        mockMvc.perform(get(RULE, workspaceB.getId(), ruleA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_NOT_FOUND"));
        mockMvc.perform(put(RULE, workspaceB.getId(), ruleA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":11,\"currency\":\"USD\",\"effectiveFrom\":\"2026-01-01\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_NOT_FOUND"));
        mockMvc.perform(post(ARCHIVE, workspaceB.getId(), ruleA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RULE_NOT_FOUND"));
        mockMvc.perform(get(OFFER_RULES, workspaceB.getId(), offerA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        mockMvc.perform(get(OFFER_RULES, workspaceB.getId(), offerA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(OFFER_RULES, workspaceA.getId(), offerA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2027-01-01\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(OFFER_RULES, workspaceB.getId(), offerA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleType\":\"PERCENTAGE\",\"rate\":10,\"currency\":\"USD\",\"effectiveFrom\":\"2027-01-01\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        assertEquals("ACTIVE", stringQuery("SELECT status FROM commission_rules WHERE id = ?", ruleA));
    }

    private void assertDecimal(String expected, String sql, UUID id) {
        BigDecimal actual = jdbcTemplate.queryForObject(sql, BigDecimal.class, id);
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private Offer fixtureOffer(Workspace workspace, UserAccount owner, String name, OfferStatus status) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = accountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Account " + name + " " + UUID.randomUUID(), null,
                "bonusarrive", "v1", owner.getId()));
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), account.getId(), null, "Program " + name, null, null, null, null, owner.getId()));
        Offer offer = Offer.create(
                workspace.getId(),
                program.getId(),
                null,
                name,
                null,
                "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null,
                null,
                null,
                "USD",
                null,
                null,
                owner.getId()
        );
        if (status == OfferStatus.ARCHIVED) {
            offer.changeStatus(OfferStatus.ARCHIVED);
        }
        return offerRepository.saveAndFlush(offer);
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

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?",
                workspaceId, action);
    }

    private String lastAuditMetadata(UUID workspaceId, String action) {
        return jdbcTemplate.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT 1",
                String.class, workspaceId, action);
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
                Path directory = Files.createTempDirectory("affiliateos-rule-http-jwt-");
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
