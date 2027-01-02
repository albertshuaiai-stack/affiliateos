package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.commission.application.CommissionLedgerService;
import com.affiliateos.backend.commission.domain.ObservationSourceKind;
import com.affiliateos.backend.commission.domain.ObservationStatus;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 4.7.3c API layer (commission.web controllers): transaction/fact/observation/
 * estimate/adjustment/settlement/payout/reconciliation/summary/as-of/recalc/
 * rebuild endpoints. The application services own permissions (commission:read
 * OWNER/ADMIN, commission:manage OWNER/ADMIN, commission:settle OWNER only),
 * locking, validation, four-eyes approval and auditing; the controllers are
 * thin (JWT subject -> actor, no-store, 201/200 per design §4.1).
 */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class CommissionApiPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final Instant NOW = Instant.now();
    private static final Instant CONVERSION_TIME = NOW.minusSeconds(3600);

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
    private JdbcTemplate jdbc;
    @Autowired
    private AffiliateNetworkRepository networkRepository;
    @Autowired
    private NetworkAccountRepository networkAccountRepository;
    @Autowired
    private ProgramRepository programRepository;
    @Autowired
    private OfferRepository offerRepository;
    @Autowired
    private ConversionRepository conversionRepository;
    @Autowired
    private CommissionLedgerService ledgerService;

    @Test
    void shouldServeCommissionReadQueriesWithPermissionsNoStoreAndTenantIsolation() throws Exception {
        World w = seedWorld();
        UserAccount agent = seedAgent(w, "ADMIN");
        UserAccount member = seedAgent(w, "MEMBER");
        Workspace otherWs = workspaceRepository.saveAndFlush(new Workspace("Other", "oth-" + UUID.randomUUID()));
        UserAccount otherOwner = seedUser("other-owner");
        seedMembership(otherOwner, otherWs, "OWNER");

        mockMvc.perform(get(BASE + "/commission-transactions", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].currency").value("USD"))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(BASE + "/commission-transactions", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(agent))
                        .param("entryType", "PLATFORM_COMMISSION")
                        .param("status", "APPROVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"));
        mockMvc.perform(get(BASE + "/commission-transactions", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("entryType", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/commission-transactions", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(BASE + "/commission-transactions/" + w.approvedEntryId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(w.approvedEntryId.toString()))
                .andExpect(jsonPath("$.entryType").value("PLATFORM_COMMISSION"))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.amount").value("9.60"));
        mockMvc.perform(get(BASE + "/commission-transactions/" + UUID.randomUUID(), w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_TRANSACTION_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/commission-transactions/" + w.approvedEntryId, otherWs.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_TRANSACTION_NOT_FOUND"));

        mockMvc.perform(get(BASE + "/commission-facts", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].conversionId").value(w.conversionId.toString()))
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.content[0].amount").value("9.60"));
        mockMvc.perform(get(BASE + "/commission-facts/" + w.conversionId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversionId").value(w.conversionId.toString()))
                .andExpect(jsonPath("$.adjustmentApprovedAmount").value("0.00"));
        mockMvc.perform(get(BASE + "/commission-facts/" + UUID.randomUUID(), w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_FACT_NOT_FOUND"));

        mockMvc.perform(get(BASE + "/commission-platform-observations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
        mockMvc.perform(get(BASE + "/commission-estimates", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get(BASE + "/settlements", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get(BASE + "/payout-records", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));

        // permissions: MEMBER 403 (commission:read is OWNER/ADMIN only), 401 without token
        mockMvc.perform(get(BASE + "/commission-transactions", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/commission-facts", w.ws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // other workspace: owner of ws2 cannot see ws1 rows (empty list / 404 by id)
        mockMvc.perform(get(BASE + "/commission-transactions", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRunAdjustmentFourEyesFlowViaHttp() throws Exception {
        World w = seedWorld();
        UserAccount owner2 = seedAgent(w, "OWNER");
        UserAccount admin = seedAgent(w, "ADMIN");
        UserAccount member = seedAgent(w, "MEMBER");

        // create ADJUSTMENT request (commission:manage) -> 201 PENDING
        String createBody = "{\"targetEntryId\":\"" + w.approvedEntryId + "\",\"kind\":\"ADJUSTMENT\",\"amount\":-1.00,"
                + "\"reason\":\"test adjustment reason\",\"idempotencyKey\":\"adj-key-1\"}";
        String created = mockMvc.perform(post(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.entryId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String adjustmentId = created.replaceAll(".*\"adjustmentId\":\"([^\"]+)\".*", "$1");

        // member cannot create; admin cannot approve (commission:settle is OWNER only)
        mockMvc.perform(post(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetEntryId\":\"" + w.approvedEntryId + "\",\"kind\":\"ADJUSTMENT\",\"amount\":-1.00,\"reason\":\"test adjustment reason\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/commission-adjustments/" + adjustmentId + "/approve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        // four-eyes: requester cannot approve own request -> 409 FOUR_EYES_REQUIRED
        mockMvc.perform(post(BASE + "/commission-adjustments/" + adjustmentId + "/approve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"self\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FOUR_EYES_REQUIRED"));
        // second OWNER approves -> 200 APPROVED with posted entry
        mockMvc.perform(post(BASE + "/commission-adjustments/" + adjustmentId + "/approve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner2))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.entryId").exists())
                .andExpect(jsonPath("$.metricDate").exists());
        mockMvc.perform(post(BASE + "/commission-adjustments/" + adjustmentId + "/approve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ADJUSTMENT_STATE"));

        // second request cancelled by its requester -> 200 CANCELLED
        String created2 = mockMvc.perform(post(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetEntryId\":\"" + w.approvedEntryId + "\",\"kind\":\"ADJUSTMENT\",\"amount\":-2.00,\"reason\":\"second adjustment reason\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String adjustment2 = created2.replaceAll(".*\"adjustmentId\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(post(BASE + "/commission-adjustments/" + adjustment2 + "/cancel", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"no longer needed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(get(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
        mockMvc.perform(get(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("kind", "ADJUSTMENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
        mockMvc.perform(get(BASE + "/commission-adjustments", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("kind", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldDriveSettlementPayoutAndReconciliationViaHttp() throws Exception {
        // conversion 2 days ago: the settlement period ends in the past so that reconciliation asOf=now is
        // >= periodEnd+1day UTC start (4.7 CommissionReconciliationService) while <= now+300s
        Instant conversionTime = NOW.minusSeconds(2 * 86_400L);
        World w = seedWorld(conversionTime);
        UserAccount member = seedAgent(w, "MEMBER");
        LocalDate day = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        String period = "\"periodStart\":\"" + day + "\",\"periodEnd\":\"" + day + "\"";

        // create settlement (commission:settle = OWNER) -> 201 DRAFT
        String settlementCreated = mockMvc.perform(post(BASE + "/settlements", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\"," + period + "}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.expectedAmount").value("9.60"))
                .andExpect(jsonPath("$.transactionCount").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        String settlementId = settlementCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post(BASE + "/settlements", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\"," + period + "}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/settlements", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\"," + period + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETTLEMENT_ALREADY_EXISTS"));

        mockMvc.perform(get(BASE + "/settlements/" + settlementId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(settlementId))
                .andExpect(jsonPath("$.status").value("DRAFT"));
        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/refresh", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/open", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"));

        // payout 4.00 -> PARTIALLY_PAID; void -> back to OPEN; payout 9.60 -> PAID; close -> CLOSED
        String payoutBody = "{\"amount\":4.00,\"currency\":\"USD\",\"paidAt\":\"" + Instant.now() + "\",\"externalPayoutId\":\"EXT-1\",\"method\":\"bank\"}";
        String payoutCreated = mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/payouts", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payoutBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECORDED"))
                .andExpect(jsonPath("$.amount").value("4.00"))
                .andReturn().getResponse().getContentAsString();
        String payoutId = payoutCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(get(BASE + "/settlements/" + settlementId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.paidAmount").value("4.00"));
        mockMvc.perform(post(BASE + "/payout-records/" + payoutId + "/void", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"bank returned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOIDED"));
        mockMvc.perform(get(BASE + "/settlements/" + settlementId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.paidAmount").value("0.00"));
        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/payouts", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":9.60,\"currency\":\"USD\",\"paidAt\":\"" + Instant.now() + "\",\"externalPayoutId\":\"EXT-2\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECORDED"));
        mockMvc.perform(get(BASE + "/payout-records", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("settlementId", settlementId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/close", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"done\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        // reconciliation: MISMATCH record -> resolve -> RESOLVED
        String reconCreated = mockMvc.perform(post(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\","
                                + "\"comparisonScope\":\"SETTLEMENT\"," + period + ",\"settlementId\":\"" + settlementId + "\","
                                + "\"platformReportedAmount\":8.00,\"platformReportedCurrency\":\"USD\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("MISMATCH"))
                .andReturn().getResponse().getContentAsString();
        String reconciliationId = reconCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + reconciliationId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(reconciliationId));
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + reconciliationId + "/resolve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":\"RESOLVED\",\"note\":\"checked with platform\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + UUID.randomUUID(), w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RECONCILIATION_NOT_FOUND"));
    }

    @Test
    void shouldServeSummaryAsOfRecalculationAndProjectionRebuildViaHttp() throws Exception {
        World w = seedWorld();
        UserAccount admin = seedAgent(w, "ADMIN");
        UserAccount member = seedAgent(w, "MEMBER");
        LocalDate day = CONVERSION_TIME.atZone(ZoneId.of("UTC")).toLocalDate();

        mockMvc.perform(get(BASE + "/commission-summary", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("dateFrom", day.toString())
                        .param("dateTo", day.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.dateFrom").value(day.toString()))
                .andExpect(jsonPath("$.byCurrency[0].currency").value("USD"))
                .andExpect(jsonPath("$.byCurrency[0].approved").value("9.60"));
        mockMvc.perform(get(BASE + "/commission-summary", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("dateFrom", day.minusDays(400).toString())
                        .param("dateTo", day.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(BASE + "/commission/reports/as-of", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("asOf", Instant.now().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.byCurrency[0].currency").value("USD"))
                .andExpect(jsonPath("$.byCurrency[0].approved").value("9.60"))
                .andExpect(jsonPath("$.formulaVersion").exists());
        mockMvc.perform(get(BASE + "/commission/reports/as-of", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/commission/reports/as-of", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("asOf", Instant.now().plusSeconds(3600).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AS_OF_OUT_OF_RANGE"));

        mockMvc.perform(post(BASE + "/commission/projection/rebuild", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.rebuilt").exists())
                .andExpect(jsonPath("$.mismatches").value(0));
        mockMvc.perform(post(BASE + "/commission/projection/rebuild", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(BASE + "/commission-recalculations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dateFrom\":\"" + day + "\",\"dateTo\":\"" + day + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.examined").exists());
        mockMvc.perform(post(BASE + "/commission-recalculations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dateFrom\":\"" + day + "\",\"dateTo\":\"" + day + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReplaySettlementAndPayoutStatusAsOfAroundOpenPayoutVoidAndClose() throws Exception {
        // 4.7.6 (D-1/D-2): as-of replay starts from the initial lifecycle states (settlement DRAFT, payout
        // RECORDED) and replays only the state changes recorded at/before asOf. A snapshot taken after creation
        // but before open must show settled=0; a snapshot taken after a payout was recorded but before it was
        // voided must show it in actualReceived. Window = the conversion's metric_date (2 days ago) so the
        // asOf guard (asOf >= dateTo+1day UTC, asOf <= now+300s) is satisfiable today.
        Instant conversionTime = NOW.minusSeconds(2 * 86_400L);
        World w = seedWorld(conversionTime);
        LocalDate day = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        String period = "\"periodStart\":\"" + day + "\",\"periodEnd\":\"" + day + "\"";

        Instant tBeforeCreate = Instant.now();
        asOfReport(w, tBeforeCreate, day, "USD", "9.60", "0.00", "0.00");

        String created = mockMvc.perform(post(BASE + "/settlements", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\"," + period + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.expectedAmount").value("9.60"))
                .andReturn().getResponse().getContentAsString();
        String settlementId = created.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        Instant tBeforeOpen = Instant.now();
        asOfReport(w, tBeforeOpen, day, "USD", "9.60", "0.00", "0.00");

        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/open", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"));
        Instant tAfterOpen = Instant.now();
        asOfReport(w, tAfterOpen, day, "USD", "9.60", "9.60", "0.00");

        String payout1 = mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/payouts", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":4.00,\"currency\":\"USD\",\"paidAt\":\"" + day + "T10:00:00Z\",\"externalPayoutId\":\"R3-B11-USD-1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECORDED"))
                .andReturn().getResponse().getContentAsString();
        String payout1Id = payout1.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        Instant tAfterRecord1 = Instant.now();
        asOfReport(w, tAfterRecord1, day, "USD", "9.60", "9.60", "4.00");

        mockMvc.perform(post(BASE + "/payout-records/" + payout1Id + "/void", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"bank returned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOIDED"));
        Instant tAfterVoid1 = Instant.now();
        asOfReport(w, tAfterVoid1, day, "USD", "9.60", "9.60", "0.00");

        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/payouts", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":9.60,\"currency\":\"USD\",\"paidAt\":\"" + day + "T11:00:00Z\",\"externalPayoutId\":\"R3-B11-USD-2\"}"))
                .andExpect(status().isCreated());
        Instant tAfterRecord2 = Instant.now();
        asOfReport(w, tAfterRecord2, day, "USD", "9.60", "9.60", "9.60");

        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/close", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"done\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
        Instant tAfterClose = Instant.now();
        asOfReport(w, tAfterClose, day, "USD", "9.60", "9.60", "9.60");

        // old snapshots reproduce unchanged after later state changes (R3-02)
        asOfReport(w, tBeforeCreate, day, "USD", "9.60", "0.00", "0.00");
        asOfReport(w, tBeforeOpen, day, "USD", "9.60", "0.00", "0.00");
        asOfReport(w, tAfterRecord1, day, "USD", "9.60", "9.60", "4.00");
        asOfReport(w, tAfterVoid1, day, "USD", "9.60", "9.60", "0.00");

        // paid_at window unchanged: a window that excludes both the settlement period and the payout paid_at
        // shows neither settled nor actualReceived (same semantics as the B11 T3/T5 observations)
        mockMvc.perform(get(BASE + "/commission/reports/as-of", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("asOf", tAfterClose.toString())
                        .param("dateFrom", day.plusDays(1).toString())
                        .param("dateTo", day.plusDays(1).toString())
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.byCurrency[0].settled").value("0.00"))
                .andExpect(jsonPath("$.byCurrency[0].actualReceived").value("0.00"));
    }

    @Test
    void shouldReplayAsOfAroundVoidedSettlementItemsAndEurPayoutWindow() throws Exception {
        // 4.7.6 (D-3): voiding a settlement flips its items to VOIDED. A snapshot taken before the void must
        // still count those items (as-of item snapshot: recorded_at <= asOf and voided_at > asOf); a snapshot
        // taken after the void counts nothing. The EUR world covers the T8-T11 style flow with paid_at inside
        // the window: open -> payout -> void -> re-record -> close, with old snapshots reproducible.
        Instant conversionTime = NOW.minusSeconds(2 * 86_400L);
        LocalDate day = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        String period = "\"periodStart\":\"" + day + "\",\"periodEnd\":\"" + day + "\"";

        // --- USD world: create -> open -> void settlement (items become VOIDED) ---
        World usd = seedWorld(conversionTime);
        Instant usdBeforeCreate = Instant.now();
        String usdCreated = mockMvc.perform(post(BASE + "/settlements", usd.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(usd.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + usd.networkAccountId + "\",\"currency\":\"USD\"," + period + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String usdSettlement = usdCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(post(BASE + "/settlements/" + usdSettlement + "/open", usd.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(usd.owner)))
                .andExpect(status().isOk());
        Instant usdBeforeVoid = Instant.now();
        mockMvc.perform(post(BASE + "/settlements/" + usdSettlement + "/void", usd.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(usd.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"R3 B11 void settlement test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOIDED"));
        Instant usdAfterVoid = Instant.now();
        asOfReport(usd, usdBeforeCreate, day, "USD", "9.60", "0.00", "0.00");
        // D-3: the settlement's items are now VOIDED in the current state, but at usdBeforeVoid the settlement
        // was OPEN and its items were not yet voided -> they still count
        asOfReport(usd, usdBeforeVoid, day, "USD", "9.60", "9.60", "0.00");
        asOfReport(usd, usdAfterVoid, day, "USD", "9.60", "0.00", "0.00");

        // --- EUR world: open -> payout -> void -> re-record -> close ---
        World eur = seedWorld(conversionTime, "EUR", new BigDecimal("90.00"), new BigDecimal("8.00"));
        String eurCreated = mockMvc.perform(post(BASE + "/settlements", eur.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(eur.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + eur.networkAccountId + "\",\"currency\":\"EUR\"," + period + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.expectedAmount").value("8.00"))
                .andReturn().getResponse().getContentAsString();
        String eurSettlement = eurCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        Instant eurBeforeOpen = Instant.now();
        asOfReport(eur, eurBeforeOpen, day, "EUR", "8.00", "0.00", "0.00");
        mockMvc.perform(post(BASE + "/settlements/" + eurSettlement + "/open", eur.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(eur.owner)))
                .andExpect(status().isOk());
        Instant eurAfterOpen = Instant.now();
        asOfReport(eur, eurAfterOpen, day, "EUR", "8.00", "8.00", "0.00");
        String eurPayout1 = mockMvc.perform(post(BASE + "/settlements/" + eurSettlement + "/payouts", eur.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(eur.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":8.00,\"currency\":\"EUR\",\"paidAt\":\"" + day + "T10:00:00Z\",\"externalPayoutId\":\"R3-B11-EUR-1\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String eurPayout1Id = eurPayout1.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        Instant eurAfterRecord1 = Instant.now();
        asOfReport(eur, eurAfterRecord1, day, "EUR", "8.00", "8.00", "8.00");
        mockMvc.perform(post(BASE + "/payout-records/" + eurPayout1Id + "/void", eur.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(eur.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"bank returned\"}"))
                .andExpect(status().isOk());
        Instant eurAfterVoid1 = Instant.now();
        asOfReport(eur, eurAfterVoid1, day, "EUR", "8.00", "8.00", "0.00");
        mockMvc.perform(post(BASE + "/settlements/" + eurSettlement + "/payouts", eur.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(eur.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":8.00,\"currency\":\"EUR\",\"paidAt\":\"" + day + "T11:00:00Z\",\"externalPayoutId\":\"R3-B11-EUR-2\"}"))
                .andExpect(status().isCreated());
        Instant eurAfterRecord2 = Instant.now();
        asOfReport(eur, eurAfterRecord2, day, "EUR", "8.00", "8.00", "8.00");
        mockMvc.perform(post(BASE + "/settlements/" + eurSettlement + "/close", eur.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(eur.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"done\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
        Instant eurAfterClose = Instant.now();
        asOfReport(eur, eurAfterClose, day, "EUR", "8.00", "8.00", "8.00");
        // EUR old snapshots reproduce: before open=0, after record=8.00, after void=0, after re-record=8.00
        asOfReport(eur, eurBeforeOpen, day, "EUR", "8.00", "0.00", "0.00");
        asOfReport(eur, eurAfterRecord1, day, "EUR", "8.00", "8.00", "8.00");
        asOfReport(eur, eurAfterVoid1, day, "EUR", "8.00", "8.00", "0.00");
        asOfReport(eur, eurAfterRecord2, day, "EUR", "8.00", "8.00", "8.00");
    }

    @Test
    void shouldEnforceReconciliationAuthorizationsAndTenantIsolation() throws Exception {
        // 4.7 §4.1 / §5 (X-03): POST /commission-reconciliations and POST /{id}/resolve are commission:settle =
        // OWNER only (ADMIN must get 403); GET list/detail is commission:read = OWNER/ADMIN; MEMBER 403 on
        // everything; anonymous 401; unknown or other-workspace records are 404 through this workspace's path
        // (resource level), while a non-member gets the workspace-level 403; every response is no-store.
        // P2-② supplementary coverage (found: the service checked commission:manage, so ADMIN was wrongly
        // allowed to create/resolve reconciliations -> fixed to commission:settle in the same commit).
        Instant conversionTime = NOW.minusSeconds(2 * 86_400L);
        World w = seedWorld(conversionTime);
        UserAccount admin = seedAgent(w, "ADMIN");
        UserAccount member = seedAgent(w, "MEMBER");
        LocalDate day = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        String period = "\"periodStart\":\"" + day + "\",\"periodEnd\":\"" + day + "\"";

        // OWNER creates + opens a settlement for the reconciliation period (SETTLEMENT scope needs it)
        String settlementCreated = mockMvc.perform(post(BASE + "/settlements", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\"," + period + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String settlementId = settlementCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(post(BASE + "/settlements/" + settlementId + "/open", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk());
        String reconBody = "{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\","
                + "\"comparisonScope\":\"SETTLEMENT\"," + period + ",\"settlementId\":\"" + settlementId + "\","
                + "\"platformReportedAmount\":8.00,\"platformReportedCurrency\":\"USD\"}";

        // create: anonymous 401, MEMBER 403, ADMIN 403 (commission:settle is OWNER only)
        mockMvc.perform(post(BASE + "/commission-reconciliations", w.ws)
                        .contentType(MediaType.APPLICATION_JSON).content(reconBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON).content(reconBody))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(reconBody))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        // OWNER creates -> 201 MISMATCH
        String reconCreated = mockMvc.perform(post(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON).content(reconBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("MISMATCH"))
                .andReturn().getResponse().getContentAsString();
        String reconciliationId = reconCreated.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        // reads: OWNER/ADMIN 200 (commission:read), MEMBER 403, anonymous 401
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + reconciliationId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(reconciliationId));
        mockMvc.perform(get(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(BASE + "/commission-reconciliations", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/commission-reconciliations", w.ws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // resolve: anonymous 401, MEMBER 403, ADMIN 403, then OWNER 200
        String resolveBody = "{\"resolution\":\"RESOLVED\",\"note\":\"checked with platform\"}";
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + reconciliationId + "/resolve", w.ws)
                        .contentType(MediaType.APPLICATION_JSON).content(resolveBody))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + reconciliationId + "/resolve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON).content(resolveBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + reconciliationId + "/resolve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(resolveBody))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        // still MISMATCH after the refused attempts (nothing changed)
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + reconciliationId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MISMATCH"));
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + reconciliationId + "/resolve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON).content(resolveBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        // unknown id: ADMIN (read) / OWNER (resolve) -> 404; MEMBER still gets the permission 403 first
        UUID unknown = UUID.randomUUID();
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + unknown, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COMMISSION_RECONCILIATION_NOT_FOUND"));
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + unknown + "/resolve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON).content(resolveBody))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RECONCILIATION_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + unknown, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        // cross-workspace (resource level): a reconciliation of another workspace is 404 through ws1's path
        World other = seedWorld(conversionTime);
        LocalDate otherDay = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        String otherPeriod = "\"periodStart\":\"" + otherDay + "\",\"periodEnd\":\"" + otherDay + "\"";
        String otherSettlement = mockMvc.perform(post(BASE + "/settlements", other.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(other.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + other.networkAccountId + "\",\"currency\":\"USD\"," + otherPeriod + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String otherSettlementId = otherSettlement.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(post(BASE + "/settlements/" + otherSettlementId + "/open", other.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(other.owner)))
                .andExpect(status().isOk());
        String otherRecon = mockMvc.perform(post(BASE + "/commission-reconciliations", other.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(other.owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + other.networkAccountId + "\",\"currency\":\"USD\","
                                + "\"comparisonScope\":\"SETTLEMENT\"," + otherPeriod + ",\"settlementId\":\"" + otherSettlementId + "\","
                                + "\"platformReportedAmount\":7.00,\"platformReportedCurrency\":\"USD\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String otherReconId = otherRecon.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        // ws1's member (OWNER) asks ws1's path for the other workspace's record -> 404 (resource level)
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + otherReconId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RECONCILIATION_NOT_FOUND"));
        mockMvc.perform(post(BASE + "/commission-reconciliations/" + otherReconId + "/resolve", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .contentType(MediaType.APPLICATION_JSON).content(resolveBody))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMISSION_RECONCILIATION_NOT_FOUND"));
        // a non-member (the other workspace's OWNER) hitting ws1's path gets the workspace-level 403
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + reconciliationId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(other.owner)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        // ws1's OWNER hitting the other workspace's path is not a member there -> workspace-level 403
        mockMvc.perform(get(BASE + "/commission-reconciliations/" + otherReconId, other.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldEnforceThePermissionMatrixForEveryCommissionEndpoint() throws Exception {
        // P2 follow-up: table-driven permission matrix over ALL 4.7 endpoints (design §4.1/§5; X-03):
        // read = commission:read (OWNER/ADMIN); manage = commission:manage (OWNER/ADMIN); settle =
        // commission:settle (OWNER only). The services check the permission before validation/resource
        // lookup, so an allowed role only needs "not 401/403" (200/201/404/409 all pass), while a denied
        // role must get exactly 403 WORKSPACE_ACCESS_DENIED and anonymous exactly 401 UNAUTHENTICATED;
        // every non-401 response must be no-store.
        Instant conversionTime = NOW.minusSeconds(2 * 86_400L);
        World w = seedWorld(conversionTime);
        UserAccount admin = seedAgent(w, "ADMIN");
        UserAccount member = seedAgent(w, "MEMBER");
        LocalDate day = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        String period = "\"periodStart\":\"" + day + "\",\"periodEnd\":\"" + day + "\"";
        String random = UUID.randomUUID().toString();
        String asOf = Instant.now().toString();
        List<String> read = List.of("OWNER", "ADMIN");
        List<String> manage = List.of("OWNER", "ADMIN");
        List<String> settle = List.of("OWNER");
        List<Endpoint> endpoints = List.of(
                new Endpoint("GET", "/commission-transactions", null, read),
                new Endpoint("GET", "/commission-transactions/" + random, null, read),
                new Endpoint("GET", "/commission-facts", null, read),
                new Endpoint("GET", "/commission-facts/" + random, null, read),
                new Endpoint("GET", "/commission-platform-observations", null, read),
                new Endpoint("GET", "/commission-estimates", null, read),
                new Endpoint("GET", "/commission-adjustments", null, read),
                new Endpoint("GET", "/commission-summary?dateFrom=" + day + "&dateTo=" + day, null, read),
                new Endpoint("GET", "/commission/reports/as-of?asOf=" + asOf + "&dateFrom=" + day + "&dateTo=" + day,
                        null, read),
                new Endpoint("POST", "/commission-adjustments",
                        "{\"targetEntryId\":\"" + w.approvedEntryId + "\",\"kind\":\"ADJUSTMENT\",\"amount\":-1.00,"
                                + "\"reason\":\"permission matrix probe\"}", manage),
                new Endpoint("POST", "/commission-adjustments/" + random + "/approve", "{}", settle),
                new Endpoint("POST", "/commission-adjustments/" + random + "/reject", "{}", settle),
                new Endpoint("POST", "/commission-adjustments/" + random + "/cancel", "{\"reason\":\"probe\"}", manage),
                new Endpoint("POST", "/commission-recalculations",
                        "{\"dateFrom\":\"" + day + "\",\"dateTo\":\"" + day + "\"}", manage),
                new Endpoint("POST", "/commission/projection/rebuild", "{}", manage),
                new Endpoint("GET", "/settlements", null, read),
                new Endpoint("GET", "/settlements/" + random, null, read),
                new Endpoint("POST", "/settlements",
                        "{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\"," + period + "}",
                        settle),
                new Endpoint("POST", "/settlements/" + random + "/refresh", null, settle),
                new Endpoint("POST", "/settlements/" + random + "/open", null, settle),
                new Endpoint("POST", "/settlements/" + random + "/void", "{\"reason\":\"probe\"}", settle),
                new Endpoint("POST", "/settlements/" + random + "/close", "{\"note\":\"probe\"}", settle),
                new Endpoint("POST", "/settlements/" + random + "/payouts",
                        "{\"amount\":1.00,\"currency\":\"USD\",\"paidAt\":\"" + asOf + "\"}", settle),
                new Endpoint("GET", "/payout-records", null, read),
                new Endpoint("GET", "/payout-records/" + random, null, read),
                new Endpoint("POST", "/payout-records/" + random + "/void", "{\"reason\":\"probe\"}", settle),
                new Endpoint("GET", "/commission-reconciliations", null, read),
                new Endpoint("GET", "/commission-reconciliations/" + random, null, read),
                new Endpoint("POST", "/commission-reconciliations",
                        "{\"networkAccountId\":\"" + w.networkAccountId + "\",\"currency\":\"USD\","
                                + "\"comparisonScope\":\"LEDGER\"," + period + ","
                                + "\"platformReportedAmount\":1.00,\"platformReportedCurrency\":\"USD\"}", settle),
                new Endpoint("POST", "/commission-reconciliations/" + random + "/resolve",
                        "{\"resolution\":\"RESOLVED\",\"note\":\"probe\"}", settle));
        assertEquals(30, endpoints.size());

        String[] roles = {"OWNER", "ADMIN", "MEMBER", "ANON"};
        int requests = 0;
        for (Endpoint endpoint : endpoints) {
            for (String role : roles) {
                MockHttpServletRequestBuilder request = "GET".equals(endpoint.method())
                        ? get(BASE + endpoint.path(), w.ws)
                        : post(BASE + endpoint.path(), w.ws);
                if (endpoint.body() != null) {
                    request = request.contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
                }
                if ("OWNER".equals(role)) {
                    request = request.header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner));
                } else if ("ADMIN".equals(role)) {
                    request = request.header(HttpHeaders.AUTHORIZATION, bearerToken(admin));
                } else if ("MEMBER".equals(role)) {
                    request = request.header(HttpHeaders.AUTHORIZATION, bearerToken(member));
                }
                MvcResult result = mockMvc.perform(request).andReturn();
                int status = result.getResponse().getStatus();
                String body = result.getResponse().getContentAsString();
                requests++;
                String where = role + " " + endpoint.method() + " " + endpoint.path() + " -> " + status;
                if ("ANON".equals(role)) {
                    assertEquals(401, status, where);
                    assertTrue(body.contains("\"code\":\"UNAUTHENTICATED\""), where + " body=" + body);
                } else if (endpoint.allowed().contains(role)) {
                    assertNotEquals(401, status, where);
                    assertNotEquals(403, status, where);
                } else {
                    assertEquals(403, status, where);
                    assertTrue(body.contains("\"code\":\"WORKSPACE_ACCESS_DENIED\""), where + " body=" + body);
                }
                if (status != 401 && status != 400) {
                    assertEquals("no-store", result.getResponse().getHeader("Cache-Control"), where);
                }
            }
        }
        assertEquals(120, requests);
    }

    @Test
    void shouldExposeRuleAndCalculationSnapshotsOnEstimateAndTransactionDetailViews() throws Exception {
        // P2-① follow-up assertion: 4.7 §4.1 expects ruleSnapshot/calculationSnapshot readable on the
        // transaction detail and estimate views (CommissionViews additive fields). Platform-originated
        // ledger entries carry no rule snapshot (rule not involved; design "可空｜规则参与时必填"), so the
        // snapshot evidence is an estimate row: seed one ACTIVE estimate with rule snapshot + calculation
        // snapshot + sha256 hash and read it back through GET /commission-estimates; the transaction detail
        // of a platform entry keeps working with the additive snapshot fields null/absent.
        Instant conversionTime = NOW.minusSeconds(2 * 86_400L);
        World w = seedWorld(conversionTime);
        LocalDate day = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        UUID estimateId = UUID.randomUUID();
        String ruleSnapshot = "{\"ruleId\":\"00000000-0000-4000-8000-000000000001\",\"ruleType\":\"PERCENTAGE\","
                + "\"rate\":\"9.8\",\"currency\":\"USD\",\"effectiveFrom\":\"2026-12-01\",\"effectiveTo\":\"\","
                + "\"version\":1,\"source\":\"MANUAL\"}";
        String calcSnapshot = "{\"baseAmount\":\"120\",\"baseCurrency\":\"USD\",\"rateApplied\":\"9.8\","
                + "\"ruleType\":\"PERCENTAGE\",\"ruleVersion\":\"1\",\"estimatedAmount\":\"11.76\"}";
        String hash = "a".repeat(64);
        jdbc.update("INSERT INTO commission_estimates (id, workspace_id, conversion_id, offer_id, network_account_id, "
                        + "metric_date, rule_type, rule_version, rule_snapshot, rule_snapshot_hash, engine_version, "
                        + "base_amount, base_currency, rate_applied, estimated_amount, currency, calculation_snapshot, "
                        + "status, effective_at, recorded_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'PERCENTAGE', '1', ?::jsonb, ?, 'v1', 120.00, 'USD', 9.8, 11.76, 'USD', "
                        + "?::jsonb, 'ACTIVE', now(), now(), now(), now())",
                estimateId, w.ws, w.conversionId, w.offerId, w.networkAccountId, day, ruleSnapshot, hash, calcSnapshot);

        mockMvc.perform(get(BASE + "/commission-estimates", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("offerId", w.offerId.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(estimateId.toString()))
                .andExpect(jsonPath("$.content[0].ruleType").value("PERCENTAGE"))
                .andExpect(jsonPath("$.content[0].ruleSnapshot.ruleType").value("PERCENTAGE"))
                .andExpect(jsonPath("$.content[0].ruleSnapshot.rate").value("9.8"))
                .andExpect(jsonPath("$.content[0].ruleSnapshot.currency").value("USD"))
                .andExpect(jsonPath("$.content[0].calculationSnapshot.estimatedAmount").value("11.76"))
                .andExpect(jsonPath("$.content[0].calculationSnapshot.rateApplied").value("9.8"))
                .andExpect(jsonPath("$.content[0].estimatedAmount").value("11.76"));

        mockMvc.perform(get(BASE + "/commission-transactions/" + w.approvedEntryId, w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(w.approvedEntryId.toString()))
                .andExpect(jsonPath("$.ruleType").doesNotExist())
                .andExpect(jsonPath("$.ruleSnapshot").doesNotExist())
                .andExpect(jsonPath("$.calculationSnapshot").doesNotExist());
    }

    private record Endpoint(String method, String path, String body, List<String> allowed) {
    }

    private void asOfReport(World w, Instant asOf, LocalDate date, String currency, String approved,
                            String settled, String actualReceived) throws Exception {
        mockMvc.perform(get(BASE + "/commission/reports/as-of", w.ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(w.owner))
                        .param("asOf", asOf.toString())
                        .param("dateFrom", date.toString())
                        .param("dateTo", date.toString())
                        .param("currency", currency))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.byCurrency[0].currency").value(currency))
                .andExpect(jsonPath("$.byCurrency[0].approved").value(approved))
                .andExpect(jsonPath("$.byCurrency[0].settled").value(settled))
                .andExpect(jsonPath("$.byCurrency[0].actualReceived").value(actualReceived));
    }

    private record World(UUID ws, UserAccount owner, UUID networkAccountId, UUID offerId, UUID conversionId,
                         UUID approvedEntryId) {
    }

    private World seedWorld() {
        return seedWorld(CONVERSION_TIME);
    }

    private World seedWorld(Instant conversionTime) {
        return seedWorld(conversionTime, "USD", new BigDecimal("120.00"), new BigDecimal("9.60"));
    }

    private World seedWorld(Instant conversionTime, String quoteCurrency, BigDecimal orderAmount, BigDecimal commission) {
        Workspace ws = workspaceRepository.saveAndFlush(new Workspace("Commission API", "capi-" + UUID.randomUUID()));
        UUID wsId = ws.getId();
        UserAccount owner = seedUser("owner");
        seedMembership(owner, ws, "OWNER");
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                wsId, networkId, "Account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                wsId, account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                wsId, program.getId(), null, "Offer", null, "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&url=", null, List.of("US"), null, "USD", null, null, null));
        Conversion conversion = conversionRepository.saveAndFlush(Conversion.create(
                wsId, account.getId(), "CV-" + UUID.randomUUID(), null, ConversionStatus.PENDING,
                orderAmount, quoteCurrency, commission, quoteCurrency, conversionTime,
                null, null, false, null, NOW));
        UUID convId = conversion.getId();
        LocalDate metricDate = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        ledgerService.ingestObservation(wsId, new CommissionLedgerService.ObservationCommand(
                convId, offer.getId(), null, account.getId(), ObservationStatus.PENDING,
                orderAmount, quoteCurrency, commission, quoteCurrency, conversionTime,
                metricDate, metricDate, ObservationSourceKind.EVENT, "api-evt-1", null));
        ledgerService.ingestObservation(wsId, new CommissionLedgerService.ObservationCommand(
                convId, offer.getId(), null, account.getId(), ObservationStatus.APPROVED,
                orderAmount, quoteCurrency, commission, quoteCurrency, conversionTime,
                metricDate, metricDate, ObservationSourceKind.EVENT, "api-evt-2", null));
        UUID approvedEntryId = jdbc.queryForObject(
                "SELECT id FROM commission_transactions WHERE workspace_id = ? AND conversion_id = ? "
                        + "AND entry_type = 'PLATFORM_COMMISSION' AND status = 'APPROVED' "
                        + "ORDER BY entry_seq DESC LIMIT 1", UUID.class, wsId, convId);
        return new World(wsId, owner, account.getId(), offer.getId(), convId, approvedEntryId);
    }

    private UserAccount seedUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test", "COMMISSION " + prefix,
                passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private UserAccount seedAgent(World world, String roleCode) {
        UserAccount user = seedUser(roleCode.toLowerCase());
        seedMembership(user, workspaceRepository.findById(world.ws()).orElseThrow(), roleCode);
        return user;
    }

    private WorkspaceMembership seedMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        return membershipRepository.saveAndFlush(membership);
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
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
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
                Path directory = Files.createTempDirectory("affiliateos-commission-api-jwt-");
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
