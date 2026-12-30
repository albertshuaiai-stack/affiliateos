package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.domain.ProgramStatus;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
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
class OfferControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String OFFERS = BASE + "/offers";
    private static final String OFFER = OFFERS + "/{offerId}";
    private static final String LANDING = "https://brand.example/landing";
    private static final String TRACKING = "https://www.bonusarrive.com/link?ad=68953&c=4216&url=";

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

    @Test
    void shouldManageOffersEndToEndWithAuditValidationAndStateMachine() throws Exception {
        Workspace workspace = createWorkspace("offer-crud");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        NetworkAccount account = fixtureAccount(workspace, owner, "Offer account", NetworkAccountStatus.ACTIVE);
        Program program = fixtureProgram(workspace, account, "Offer program", ProgramStatus.ACTIVE);

        String created = mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\" Brand offer \","
                                + "\"externalOfferId\":\" ad-68953 \",\"description\":\" desc \","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\","
                                + "\"termsUrl\":\"https://brand.example/terms\","
                                + "\"countries\":[\"us\",\"US\",\"ca\"],\"category\":\" retail \",\"currency\":\"usd\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.programId").value(program.getId().toString()))
                .andExpect(jsonPath("$.networkAccountId").value(account.getId().toString()))
                .andExpect(jsonPath("$.externalOfferId").value("ad-68953"))
                .andExpect(jsonPath("$.name").value("Brand offer"))
                .andExpect(jsonPath("$.description").value("desc"))
                .andExpect(jsonPath("$.landingUrl").value(LANDING))
                .andExpect(jsonPath("$.trackingUrl").value(TRACKING))
                .andExpect(jsonPath("$.termsUrl").value("https://brand.example/terms"))
                .andExpect(jsonPath("$.countries.length()").value(2))
                .andExpect(jsonPath("$.countries[0]").value("US"))
                .andExpect(jsonPath("$.countries[1]").value("CA"))
                .andExpect(jsonPath("$.category").value("retail"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andReturn().getResponse().getContentAsString();
        UUID offerId = UUID.fromString(JsonPath.read(created, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_OFFER_CREATED"));
        assertTrue(lastAuditMetadata(workspace.getId(), "AFFILIATE_OFFER_CREATED").contains("ad-68953"));

        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Second offer\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isCreated());
        assertEquals(2, auditCount(workspace.getId(), "AFFILIATE_OFFER_CREATED"));

        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Dup\","
                                + "\"externalOfferId\":\"ad-68953\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + UUID.randomUUID() + "\",\"name\":\"Missing program\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROGRAM_NOT_FOUND"));
        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Bad status\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\","
                                + "\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));

        // Validation failures
        String[] invalidBodies = new String[]{
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Bad scheme\",\"landingUrl\":\"javascript:alert(1)\",\"trackingUrl\":\"" + TRACKING + "\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Gclid landing\",\"landingUrl\":\"https://brand.example/landing?gclid=abc\",\"trackingUrl\":\"" + TRACKING + "\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Irclickid\",\"landingUrl\":\"https://brand.example/landing?irclickid=1\",\"trackingUrl\":\"" + TRACKING + "\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Subid\",\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"https://www.bonusarrive.com/link?subid=1\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Sub2id\",\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"https://www.bonusarrive.com/link?sub2id=1\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Currency\",\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\",\"currency\":\"usd1\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"Terms\",\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\",\"termsUrl\":\"javascript:alert(1)\"}",
                "{\"programId\":\"" + program.getId() + "\",\"name\":\"   \",\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"
        };
        for (String invalidBody : invalidBodies) {
            mockMvc.perform(post(OFFERS, workspace.getId())
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        StringBuilder tooManyCountries = new StringBuilder("{\"programId\":\"" + program.getId()
                + "\",\"name\":\"Many countries\",\"landingUrl\":\"" + LANDING
                + "\",\"trackingUrl\":\"" + TRACKING + "\",\"countries\":[");
        for (int i = 0; i < 51; i++) {
            if (i > 0) {
                tooManyCountries.append(',');
            }
            tooManyCountries.append('"').append((char) ('A' + i / 26)).append((char) ('A' + i % 26)).append('"');
        }
        tooManyCountries.append("]}");
        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tooManyCountries.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // Parent state guards
        Program archivedProgram = fixtureProgram(workspace, account, "Archived program", ProgramStatus.ACTIVE);
        archivedProgram.changeStatus(ProgramStatus.ARCHIVED);
        programRepository.saveAndFlush(archivedProgram);
        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + archivedProgram.getId() + "\",\"name\":\"Under archived program\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));

        NetworkAccount disabledAccount = fixtureAccount(workspace, owner, "Disabled account", NetworkAccountStatus.DISABLED);
        Program programUnderDisabled = fixtureProgram(workspace, disabledAccount, "Program under disabled", ProgramStatus.ACTIVE);
        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + programUnderDisabled.getId() + "\",\"name\":\"Under disabled account\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));

        // Queries
        mockMvc.perform(get(OFFERS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.page").value(0));
        mockMvc.perform(get(OFFERS + "?programId=" + program.getId(), workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(OFFERS + "?status=ACTIVE", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(OFFERS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(OFFERS + "?page=-1", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(OFFERS + "?includeArchived=true", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(OFFER, workspace.getId(), offerId).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Brand offer"));

        // Update all editable fields
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalOfferId\":\" ad-new \",\"name\":\"Renamed offer\",\"description\":\"\","
                                + "\"landingUrl\":\"https://brand.example/new\","
                                + "\"trackingUrl\":\"https://www.bonusarrive.com/link?ad=1&c=2&url=\","
                                + "\"termsUrl\":\"\",\"countries\":[\"gb\"],\"category\":\"\",\"currency\":\"eur\",\"status\":\"PAUSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalOfferId").value("ad-new"))
                .andExpect(jsonPath("$.name").value("Renamed offer"))
                .andExpect(jsonPath("$.description").isEmpty())
                .andExpect(jsonPath("$.landingUrl").value("https://brand.example/new"))
                .andExpect(jsonPath("$.trackingUrl").value("https://www.bonusarrive.com/link?ad=1&c=2&url="))
                .andExpect(jsonPath("$.termsUrl").isEmpty())
                .andExpect(jsonPath("$.countries.length()").value(1))
                .andExpect(jsonPath("$.countries[0]").value("GB"))
                .andExpect(jsonPath("$.category").isEmpty())
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.status").value("PAUSED"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_OFFER_UPDATED"));
        String metadata = lastAuditMetadata(workspace.getId(), "AFFILIATE_OFFER_UPDATED");
        for (String field : List.of("external_offer_id", "name", "description", "landing_url", "tracking_url",
                "terms_url", "countries", "category", "currency", "status")) {
            assertTrue(metadata.contains(field), "missing changed field in audit metadata: " + field);
        }

        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed offer"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_OFFER_UPDATED"));

        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"EXPIRED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PAUSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trackingUrl\":\"https://www.bonusarrive.com/link?subid=1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(OFFER, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        mockMvc.perform(put(OFFER, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));

        // Archived offers are hidden by default; includeArchived requires manage
        mockMvc.perform(get(OFFERS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(OFFERS + "?includeArchived=true", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // Member cannot manage offers
        mockMvc.perform(post(OFFERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Member offer\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(OFFER, workspace.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Member rename\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldIsolateOffersAcrossWorkspaces() throws Exception {
        Workspace workspaceA = createWorkspace("offer-a");
        UserAccount ownerA = createActiveUser("owner-a");
        createMembership(ownerA, workspaceA, "OWNER");
        Workspace workspaceB = createWorkspace("offer-b");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(ownerB, workspaceB, "OWNER");

        NetworkAccount account = fixtureAccount(workspaceA, ownerA, "Offer account A", NetworkAccountStatus.ACTIVE);
        Program program = fixtureProgram(workspaceA, account, "Offer program A", ProgramStatus.ACTIVE);
        String created = mockMvc.perform(post(OFFERS, workspaceA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Offer A\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID offerId = UUID.fromString(JsonPath.read(created, "$.id"));

        mockMvc.perform(get(OFFER, workspaceB.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        mockMvc.perform(put(OFFER, workspaceB.getId(), offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
        mockMvc.perform(get(OFFERS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(OFFERS, workspaceA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Cross create\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(OFFERS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"programId\":\"" + program.getId() + "\",\"name\":\"Cross parent\","
                                + "\"landingUrl\":\"" + LANDING + "\",\"trackingUrl\":\"" + TRACKING + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROGRAM_NOT_FOUND"));
        assertEquals("Offer A", stringQuery("SELECT name FROM offers WHERE id = ?", offerId));
    }

    private NetworkAccount fixtureAccount(
            Workspace workspace,
            UserAccount owner,
            String label,
            NetworkAccountStatus status
    ) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = NetworkAccount.create(
                workspace.getId(), networkId, label, null, "bonusarrive", "v1", owner.getId());
        if (status == NetworkAccountStatus.DISABLED) {
            account.changeStatus(NetworkAccountStatus.DISABLED);
        }
        return accountRepository.saveAndFlush(account);
    }

    private Program fixtureProgram(
            Workspace workspace,
            NetworkAccount account,
            String name,
            ProgramStatus status
    ) {
        Program program = Program.create(
                workspace.getId(), account.getId(), null, name, null, null, null, null, null);
        if (status == ProgramStatus.ARCHIVED) {
            program.changeStatus(ProgramStatus.ARCHIVED);
        }
        return programRepository.saveAndFlush(program);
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
                Path directory = Files.createTempDirectory("affiliateos-offer-http-jwt-");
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
