package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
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
class CampaignTrackingPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String CAMPAIGNS = BASE + "/campaigns";
    private static final String PLACEMENTS = CAMPAIGNS + "/{campaignId}/placements";
    private static final String PLACEMENT = BASE + "/placements/{placementId}";
    private static final String LINKS = CAMPAIGNS + "/{campaignId}/tracking-links";
    private static final String LINK = BASE + "/tracking-links/{linkId}";
    private static final String TRAFFIC_SOURCES = BASE + "/traffic-sources";
    private static final String LANDING = "https://brand.example/landing";
    private static final String FINAL_URL = LANDING
            + "?utm_source=google&utm_medium=cpc&utm_campaign=brand-us&utm_content=hero";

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
    private NetworkAccountRepository networkAccountRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Test
    void shouldManagePlacementsTrackingLinksAndShortRedirects() throws Exception {
        Workspace workspace = createWorkspace("tracking");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        Offer offer = fixtureOffer(workspace);
        String campaign = createCampaign(owner, workspace, offer);
        UUID campaignId = UUID.fromString(JsonPath.read(campaign, "$.id"));
        UUID googleSourceId = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT id::text FROM traffic_sources WHERE code = 'GOOGLE_ADS'", String.class));

        mockMvc.perform(get(TRAFFIC_SOURCES, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[?(@.code == 'GOOGLE_ADS')]").exists());
        mockMvc.perform(get(TRAFFIC_SOURCES, workspace.getId()))
                .andExpect(status().isUnauthorized());

        String placement = mockMvc.perform(post(PLACEMENTS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + googleSourceId + "\",\"name\":\" Google Search - brand \","
                                + "\"placementType\":\"search\",\"externalPlacementId\":\"pl-1\",\"country\":\"us\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.name").value("Google Search - brand"))
                .andExpect(jsonPath("$.sourceCode").value("GOOGLE_ADS"))
                .andExpect(jsonPath("$.placementType").value("SEARCH"))
                .andExpect(jsonPath("$.country").value("US"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        UUID placementId = UUID.fromString(JsonPath.read(placement, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "PLACEMENT_CREATED"));
        mockMvc.perform(post(PLACEMENTS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + googleSourceId + "\",\"name\":\"Google Search - brand\",\"placementType\":\"SEARCH\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(PLACEMENTS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + googleSourceId + "\",\"name\":\"Bad type\",\"placementType\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(PLACEMENTS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + UUID.randomUUID() + "\",\"name\":\"No source\",\"placementType\":\"SEARCH\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRAFFIC_SOURCE_NOT_FOUND"));
        mockMvc.perform(post(PLACEMENTS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + googleSourceId + "\",\"name\":\"Member\",\"placementType\":\"SEARCH\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(PLACEMENTS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(put(PLACEMENT, workspace.getId(), placementId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed placement\",\"status\":\"PAUSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed placement"))
                .andExpect(jsonPath("$.status").value("PAUSED"));
        assertEquals(1, auditCount(workspace.getId(), "PLACEMENT_UPDATED"));
        mockMvc.perform(put(PLACEMENT, workspace.getId(), placementId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(PLACEMENT, workspace.getId(), placementId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(PLACEMENT, workspace.getId(), placementId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"After archive\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_PLACEMENT_STATE"));
        mockMvc.perform(put(PLACEMENT, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACEMENT_NOT_FOUND"));

        String link = mockMvc.perform(post(LINKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationUrl\":\"" + LANDING + "\",\"placementId\":\"" + placementId + "\","
                                + "\"trafficSourceId\":\"" + googleSourceId + "\",\"utmSource\":\"google\","
                                + "\"utmMedium\":\"cpc\",\"utmCampaign\":\"brand-us\",\"utmContent\":\"hero\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.shortPath").value(org.hamcrest.Matchers.startsWith("/api/v1/t/")))
                .andExpect(jsonPath("$.finalUrl").value(FINAL_URL))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.destinationUrl").value(LANDING))
                .andReturn().getResponse().getContentAsString();
        UUID linkId = UUID.fromString(JsonPath.read(link, "$.id"));
        String shortCode = JsonPath.read(link, "$.shortCode");
        assertEquals(10, shortCode.length());
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_TRACKING_LINK_CREATED"));
        String second = mockMvc.perform(post(LINKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationUrl\":\"https://www.bonusarrive.com/link?ad=1&c=2\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.finalUrl").value("https://www.bonusarrive.com/link?ad=1&c=2"))
                .andReturn().getResponse().getContentAsString();
        assertNotEquals(shortCode, (String) JsonPath.read(second, "$.shortCode"));
        UUID secondId = UUID.fromString(JsonPath.read(second, "$.id"));
        mockMvc.perform(put(LINK, workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        for (String invalid : List.of(
                "{\"destinationUrl\":\"https://evil.example/landing\"}",
                "{\"destinationUrl\":\"https://brand.example/landing?subid=1\"}",
                "{\"destinationUrl\":\"https://brand.example/landing?gclid=1\"}",
                "{\"destinationUrl\":\"javascript:alert(1)\"}",
                "{\"destinationUrl\":\"" + LANDING + "\",\"utmContent\":\"bad value!\"}")) {
            mockMvc.perform(post(LINKS, workspace.getId(), campaignId)
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mockMvc.perform(post(LINKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationUrl\":\"" + LANDING + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(LINKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/t/{shortCode}", shortCode))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", FINAL_URL))
                .andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(get("/api/v1/t/{shortCode}", "NoSuchCode1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRACKING_LINK_NOT_FOUND"));

        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"utmContent\":\"v2\",\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.finalUrl").value(org.hamcrest.Matchers.endsWith("utm_content=v2")));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_TRACKING_LINK_UPDATED"));
        mockMvc.perform(get("/api/v1/t/{shortCode}", shortCode))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(get("/api/v1/t/{shortCode}", shortCode))
                .andExpect(status().isFound());
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_TRACKING_LINK_DISABLED"));
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"utmContent\":\"after\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRACKING_LINK_STATE"));
        mockMvc.perform(get("/api/v1/t/{shortCode}", shortCode))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRACKING_LINK_STATE"));
        mockMvc.perform(put(LINK, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"utmContent\":\"x\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRACKING_LINK_NOT_FOUND"));
        mockMvc.perform(put(LINK, workspace.getId(), linkId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"utmContent\":\"x\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(LINKS, workspace.getId(), campaignId))
                .andExpect(status().isUnauthorized());
        assertEquals(LANDING, stringQuery("SELECT destination_url FROM tracking_links WHERE id = ?", linkId));
    }

    @Test
    void shouldIsolateTrackingResourcesAcrossWorkspaces() throws Exception {
        Workspace workspaceA = createWorkspace("tracking-a");
        UserAccount ownerA = createActiveUser("owner-a");
        createMembership(ownerA, workspaceA, "OWNER");
        Workspace workspaceB = createWorkspace("tracking-b");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(ownerB, workspaceB, "OWNER");
        Offer offerA = fixtureOffer(workspaceA);
        String campaign = createCampaign(ownerA, workspaceA, offerA);
        UUID campaignA = UUID.fromString(JsonPath.read(campaign, "$.id"));
        UUID googleSourceId = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT id::text FROM traffic_sources WHERE code = 'GOOGLE_ADS'", String.class));
        String placement = mockMvc.perform(post(PLACEMENTS, workspaceA.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + googleSourceId + "\",\"name\":\"Placement A\",\"placementType\":\"SEARCH\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID placementA = UUID.fromString(JsonPath.read(placement, "$.id"));
        String link = mockMvc.perform(post(LINKS, workspaceA.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationUrl\":\"" + LANDING + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID linkA = UUID.fromString(JsonPath.read(link, "$.id"));
        String shortCode = JsonPath.read(link, "$.shortCode");

        mockMvc.perform(get(PLACEMENTS, workspaceB.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));
        mockMvc.perform(put(PLACEMENT, workspaceB.getId(), placementA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACEMENT_NOT_FOUND"));
        mockMvc.perform(get(LINKS, workspaceB.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));
        mockMvc.perform(put(LINK, workspaceB.getId(), linkA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"utmContent\":\"hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRACKING_LINK_NOT_FOUND"));
        mockMvc.perform(post(PLACEMENTS, workspaceA.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + googleSourceId + "\",\"name\":\"Cross\",\"placementType\":\"SEARCH\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(LINKS, workspaceA.getId(), campaignA)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationUrl\":\"" + LANDING + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(TRAFFIC_SOURCES, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        // short links are globally resolvable (public redirect) regardless of the caller's workspace
        mockMvc.perform(get("/api/v1/t/{shortCode}", shortCode))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", LANDING));
    }

    private Offer fixtureOffer(Workspace workspace) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8),
                "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, "Brand offer", "desc",
                LANDING, "https://www.bonusarrive.com/link?ad=68953&c=4216&url=", null,
                List.of("US"), null, "USD", null, null, null));
        offer.changeExternalOfferId("ext-" + offer.getId());
        return offerRepository.saveAndFlush(offer);
    }

    private String createCampaign(UserAccount owner, Workspace workspace, Offer offer) throws Exception {
        return mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Brand " + UUID.randomUUID()
                                + "\",\"country\":\"US\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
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

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?", workspaceId, action);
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
                Path directory = Files.createTempDirectory("affiliateos-campaign-tracking-jwt-");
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
