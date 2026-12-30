package com.affiliateos.backend.campaign.web;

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
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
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
class CampaignControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String CAMPAIGNS = BASE + "/campaigns";
    private static final String CAMPAIGN = CAMPAIGNS + "/{campaignId}";
    private static final String AD_GROUPS = CAMPAIGNS + "/{campaignId}/ad-groups";
    private static final String AD_GROUP = BASE + "/ad-groups/{adGroupId}";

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

    @Autowired
    private CampaignRepository campaignRepository;

    @Test
    void shouldManageCampaignsAndAdGroupsEndToEnd() throws Exception {
        Workspace workspace = createWorkspace("campaign-crud");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        Offer offer = fixtureOffer(workspace, "Brand offer", OfferStatus.ACTIVE);
        Offer archivedOffer = fixtureOffer(workspace, "Archived offer", OfferStatus.ARCHIVED);

        String created = mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Brand US\",\"country\":\"us\","
                                + "\"dailyBudget\":50,\"budgetCurrency\":\"usd\",\"targetType\":\"ROAS\",\"targetValue\":1.5,"
                                + "\"startDate\":\"2026-01-01\",\"endDate\":\"2026-12-31\",\"description\":\"desc\","
                                + "\"tags\":[\"Brand\",\"us\"],\"adGroupName\":\"Main group\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.startsWith("brand-us-")))
                .andExpect(jsonPath("$.country").value("US"))
                .andExpect(jsonPath("$.budgetCurrency").value("USD"))
                .andExpect(jsonPath("$.targetType").value("ROAS"))
                .andExpect(jsonPath("$.offerId").value(offer.getId().toString()))
                .andExpect(jsonPath("$.offerName").value("Brand offer"))
                .andExpect(jsonPath("$.trafficSourceCode").value("GOOGLE_ADS"))
                .andExpect(jsonPath("$.autoTagging").value(true))
                .andExpect(jsonPath("$.tags.length()").value(2))
                .andExpect(jsonPath("$.tags[0]").value("brand"))
                .andExpect(jsonPath("$.tags[1]").value("us"))
                .andExpect(jsonPath("$.adGroups.length()").value(1))
                .andExpect(jsonPath("$.adGroups[0].name").value("Main group"))
                .andExpect(jsonPath("$.adGroups[0].status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        UUID campaignId = UUID.fromString(JsonPath.read(created, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_CREATED"));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_TAG_UPDATED"));
        assertTrue(lastAuditMetadata(workspace.getId(), "CAMPAIGN_CREATED").contains(offer.getId().toString()));

        String second = mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Brand CA\",\"code\":\"brand-ca\","
                                + "\"country\":\"CA\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("brand-ca"))
                .andExpect(jsonPath("$.targetType").value("NONE"))
                .andExpect(jsonPath("$.targetValue").doesNotExist())
                .andExpect(jsonPath("$.adGroups[0].name").value("Main"))
                .andReturn().getResponse().getContentAsString();
        UUID secondId = UUID.fromString(JsonPath.read(second, "$.id"));

        mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Dup\",\"code\":\"brand-ca\",\"country\":\"US\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + UUID.randomUUID() + "\",\"name\":\"Missing offer\",\"country\":\"US\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        for (String invalid : List.of(
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Bad country\",\"country\":\"GB\"}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Bad code\",\"code\":\"Bad Code\",\"country\":\"US\"}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Bad dates\",\"country\":\"US\",\"startDate\":\"2026-02-01\",\"endDate\":\"2026-01-01\"}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Bad date\",\"country\":\"US\",\"startDate\":\"2026-13-01\"}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"CPA no value\",\"country\":\"US\",\"targetType\":\"CPA\"}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Bad target\",\"country\":\"US\",\"targetType\":\"BOGUS\"}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Bad tag\",\"country\":\"US\",\"tags\":[\"bad tag!\"]}",
                "{\"offerId\":\"" + offer.getId() + "\",\"name\":\"\",\"country\":\"US\"}")) {
            mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + archivedOffer.getId() + "\",\"name\":\"Archived offer campaign\",\"country\":\"US\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(CAMPAIGNS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").exists());
        mockMvc.perform(get(CAMPAIGNS + "?offerId=" + offer.getId(), workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(CAMPAIGNS + "?status=DRAFT", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(CAMPAIGNS + "?country=CA", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(secondId.toString()));
        mockMvc.perform(get(CAMPAIGNS + "?tag=brand", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(campaignId.toString()));
        mockMvc.perform(get(CAMPAIGNS + "?googleAdsCustomerId=123-456-7890", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(CAMPAIGNS + "?includeArchived=true", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(CAMPAIGNS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(CAMPAIGNS + "?page=-1", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get(CAMPAIGN, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.campaign.code").exists())
                .andExpect(jsonPath("$.campaign.tags.length()").value(2))
                .andExpect(jsonPath("$.offer.offerId").value(offer.getId().toString()))
                .andExpect(jsonPath("$.offer.externalOfferId").value("ext-" + offer.getId()))
                .andExpect(jsonPath("$.offer.landingUrl").value("https://brand.example/landing"))
                .andExpect(jsonPath("$.offer.networkCode").value("bonusarrive"))
                .andExpect(jsonPath("$.offer.accountExternalAccountId").value(org.hamcrest.Matchers.startsWith("publisher-")))
                .andExpect(jsonPath("$.mappings.length()").value(0));
        mockMvc.perform(get(CAMPAIGN, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));

        mockMvc.perform(put(CAMPAIGN, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Brand US v2\",\"description\":\"\",\"dailyBudget\":75,"
                                + "\"budgetCurrency\":\"eur\",\"targetType\":\"CPA\",\"targetValue\":20,"
                                + "\"tags\":[\"us\",\"google\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Brand US v2"))
                .andExpect(jsonPath("$.description").doesNotExist())
                .andExpect(jsonPath("$.budgetCurrency").value("EUR"))
                .andExpect(jsonPath("$.targetType").value("CPA"))
                .andExpect(jsonPath("$.targetValue").value(20))
                .andExpect(jsonPath("$.tags.length()").value(2))
                .andExpect(jsonPath("$.tags[0]").value("google"));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_UPDATED"));
        String updateMeta = lastAuditMetadata(workspace.getId(), "CAMPAIGN_UPDATED");
        for (String field : List.of("name", "description", "daily_budget", "budget_currency", "target_type", "target_value")) {
            assertTrue(updateMeta.contains(field), "missing change field " + field);
        }
        assertEquals(2, auditCount(workspace.getId(), "CAMPAIGN_TAG_UPDATED"));

        mockMvc.perform(put(CAMPAIGN, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Brand US v2"));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_UPDATED"));

        mockMvc.perform(put(CAMPAIGN, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(CAMPAIGN, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));

        // Ad groups
        String group = mockMvc.perform(post(AD_GROUPS, workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Second group\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        UUID groupId = UUID.fromString(JsonPath.read(group, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "AD_GROUP_CREATED"));
        mockMvc.perform(post(AD_GROUPS, workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Second group\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(get(AD_GROUPS, workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), groupId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed group\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed group"))
                .andExpect(jsonPath("$.status").value("DRAFT"));
        assertEquals(1, auditCount(workspace.getId(), "AD_GROUP_UPDATED"));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), groupId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AD_GROUP_STATE"));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), groupId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PAUSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AD_GROUP_STATE"));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), groupId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), groupId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
        assertEquals(2, auditCount(workspace.getId(), "AD_GROUP_UPDATED"));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), groupId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"After archive\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AD_GROUP_STATE"));
        mockMvc.perform(put(AD_GROUP, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AD_GROUP_NOT_FOUND"));

        // State machine: legacy fixture activation for pause/resume/complete paths
        String active = mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Brand Active\",\"code\":\"brand-active\",\"country\":\"US\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID activeId = UUID.fromString(JsonPath.read(active, "$.id"));
        Campaign activeCampaign = campaignRepository.findByIdAndWorkspaceId(activeId, workspace.getId()).orElseThrow();
        activeCampaign.activateOnLaunchResult();
        campaignRepository.saveAndFlush(activeCampaign);

        mockMvc.perform(post(CAMPAIGNS + "/{id}/pause", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/pause", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/resume", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/complete", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/resume", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/archive", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/archive", workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));
        assertEquals(4, auditCount(workspace.getId(), "CAMPAIGN_STATUS_CHANGED"));
        assertTrue(lastAuditMetadata(workspace.getId(), "CAMPAIGN_STATUS_CHANGED").contains("ARCHIVED"));

        // DRAFT cannot pause/complete; DRAFT can archive
        mockMvc.perform(post(CAMPAIGNS + "/{id}/pause", workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/complete", workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict());
        mockMvc.perform(post(CAMPAIGNS + "/{id}/archive", workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
        mockMvc.perform(put(CAMPAIGN, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"After archive\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));
        mockMvc.perform(put(CAMPAIGN, workspace.getId(), activeId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"After archive\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));

        mockMvc.perform(get(CAMPAIGNS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(secondId.toString()));
        mockMvc.perform(get(CAMPAIGNS + "?includeArchived=true", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));

        // Roles
        mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Member\",\"country\":\"US\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(CAMPAIGN, workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Member rename\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(CAMPAIGNS + "/{id}/pause", workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(AD_GROUPS, workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Member group\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(CAMPAIGNS, workspace.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldIsolateCampaignsAndAdGroupsAcrossWorkspaces() throws Exception {
        Workspace workspaceA = createWorkspace("campaign-a");
        UserAccount ownerA = createActiveUser("owner-a");
        createMembership(ownerA, workspaceA, "OWNER");
        Workspace workspaceB = createWorkspace("campaign-b");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(ownerB, workspaceB, "OWNER");

        Offer offerA = fixtureOffer(workspaceA, "Offer A", OfferStatus.ACTIVE);
        Offer offerB = fixtureOffer(workspaceB, "Offer B", OfferStatus.ACTIVE);
        String created = mockMvc.perform(post(CAMPAIGNS, workspaceA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offerA.getId() + "\",\"name\":\"Campaign A\",\"code\":\"campaign-a\",\"country\":\"US\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID campaignA = UUID.fromString(JsonPath.read(created, "$.id"));
        UUID groupA = UUID.fromString(JsonPath.read(created, "$.adGroups[0].id"));

        mockMvc.perform(get(CAMPAIGN, workspaceB.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));
        mockMvc.perform(put(CAMPAIGN, workspaceB.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));
        mockMvc.perform(post(CAMPAIGNS + "/{id}/archive", workspaceB.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(AD_GROUP, workspaceB.getId(), groupA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AD_GROUP_NOT_FOUND"));
        mockMvc.perform(get(CAMPAIGNS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(CAMPAIGNS, workspaceA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offerA.getId() + "\",\"name\":\"Cross create\",\"country\":\"US\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(CAMPAIGNS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offerA.getId() + "\",\"name\":\"Foreign offer\",\"country\":\"US\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        mockMvc.perform(post(CAMPAIGNS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offerB.getId() + "\",\"name\":\"Campaign B\",\"code\":\"campaign-a\",\"country\":\"US\"}"))
                .andExpect(status().isCreated());
    }

    private Offer fixtureOffer(Workspace workspace, String name, OfferStatus status) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = accountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8),
                "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, name, "desc",
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null, List.of("US", "CA"), null, "USD", null, null, null));
        offer.changeExternalOfferId("ext-" + offer.getId());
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
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").keyId(TEST_JWT_KEY_ID).build();
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("HTTP " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test",
                "HTTP " + prefix, passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        return membershipRepository.saveAndFlush(membership);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?", workspaceId, action);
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
                Path directory = Files.createTempDirectory("affiliateos-campaign-http-jwt-");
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
