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

    private record World(UUID ws, UserAccount owner, UUID networkAccountId, UUID offerId, UUID conversionId,
                         UUID approvedEntryId) {
    }

    private World seedWorld() {
        return seedWorld(CONVERSION_TIME);
    }

    private World seedWorld(Instant conversionTime) {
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
                new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", conversionTime,
                null, null, false, null, NOW));
        UUID convId = conversion.getId();
        LocalDate metricDate = conversionTime.atZone(ZoneId.of("UTC")).toLocalDate();
        ledgerService.ingestObservation(wsId, new CommissionLedgerService.ObservationCommand(
                convId, offer.getId(), null, account.getId(), ObservationStatus.PENDING,
                new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", conversionTime,
                metricDate, metricDate, ObservationSourceKind.EVENT, "api-evt-1", null));
        ledgerService.ingestObservation(wsId, new CommissionLedgerService.ObservationCommand(
                convId, offer.getId(), null, account.getId(), ObservationStatus.APPROVED,
                new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", conversionTime,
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
