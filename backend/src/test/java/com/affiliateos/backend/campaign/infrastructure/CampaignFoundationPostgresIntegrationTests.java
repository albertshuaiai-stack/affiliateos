package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.campaign.domain.Ad;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignAdMapping;
import com.affiliateos.backend.campaign.domain.CampaignOffer;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.domain.CampaignTag;
import com.affiliateos.backend.campaign.domain.LaunchTask;
import com.affiliateos.backend.campaign.domain.LaunchTaskAction;
import com.affiliateos.backend.campaign.domain.LaunchTaskResult;
import com.affiliateos.backend.campaign.domain.LaunchTaskStatus;
import com.affiliateos.backend.campaign.domain.Placement;
import com.affiliateos.backend.campaign.domain.PlacementType;
import com.affiliateos.backend.campaign.domain.TargetType;
import com.affiliateos.backend.campaign.domain.TrafficSource;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.domain.TrackingLink;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class CampaignFoundationPostgresIntegrationTests {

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
    }

    @Autowired
    private TrafficSourceRepository trafficSourceRepository;

    @Autowired
    private TrafficSourceAccountRepository accountRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private CampaignOfferRepository campaignOfferRepository;

    @Autowired
    private AdGroupRepository adGroupRepository;

    @Autowired
    private AdRepository adRepository;

    @Autowired
    private CampaignAdMappingRepository mappingRepository;

    @Autowired
    private PlacementRepository placementRepository;

    @Autowired
    private TrackingLinkRepository trackingLinkRepository;

    @Autowired
    private CampaignTagRepository tagRepository;

    @Autowired
    private LaunchTaskRepository launchTaskRepository;

    @Autowired
    private LaunchTaskResultRepository launchTaskResultRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository networkAccountRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Workspace workspace;
    private Workspace otherWorkspace;
    private Offer offer;
    private Offer otherOffer;
    private UUID googleAdsSourceId;

    @BeforeEach
    void setUp() {
        workspace = workspaceRepository.saveAndFlush(
                new Workspace("Campaign " + UUID.randomUUID(), "campaign-" + UUID.randomUUID()));
        otherWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Other " + UUID.randomUUID(), "other-" + UUID.randomUUID()));
        googleAdsSourceId = trafficSourceRepository.findByCode("GOOGLE_ADS").orElseThrow().getId();
        offer = createOffer(workspace, "Offer " + UUID.randomUUID());
        otherOffer = createOffer(otherWorkspace, "Other offer " + UUID.randomUUID());
    }

    private Offer createOffer(Workspace ws, String name) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                ws.getId(), networkId, "Account " + UUID.randomUUID(), "pub-" + UUID.randomUUID(),
                "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                ws.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        return offerRepository.saveAndFlush(Offer.create(
                ws.getId(), program.getId(), null, name, null,
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null, List.of("US"), null, "USD", null, null, null));
    }

    private Campaign newCampaign(String code) {
        return campaignRepository.saveAndFlush(Campaign.create(
                workspace.getId(), googleAdsSourceId, offer.getId(), "Campaign " + code, code, "desc",
                "US", "en-US", new BigDecimal("50"), "USD", TargetType.ROAS, new BigDecimal("1.5"),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"), null, true, null));
    }

    private TrafficSourceAccount newAccount(Workspace ws) {
        String tokenHash = (UUID.randomUUID().toString() + UUID.randomUUID().toString())
                .replace("-", "").substring(0, 64);
        String customer = "123-456-" + (1000 + (int) (Math.random() * 8999));
        return accountRepository.saveAndFlush(TrafficSourceAccount.create(
                ws.getId(), "GOOGLE_ADS", customer,
                "Main account", "USD", "Asia/Shanghai", tokenHash, null));
    }

    @Test
    void trafficSourceCatalogIsSeeded() {
        List<String> codes = trafficSourceRepository.findAllByOrderByCodeAsc().stream()
                .map(TrafficSource::getCode).toList();
        assertTrue(codes.containsAll(List.of("GOOGLE_ADS", "BING_ADS", "META", "TIKTOK", "PINTEREST",
                "EMAIL", "ORGANIC", "OTHER")));
        assertEquals(8, codes.size());
    }

    @Test
    void persistsPhaseAFoundationEntitiesAndRoundTripsJson() {
        TrafficSourceAccount account = newAccount(workspace);
        assertEquals("GOOGLE_ADS", account.getTrafficSource());
        Campaign campaign = newCampaign("brand-us");
        assertEquals(workspace.getId(), campaign.getWorkspaceId());

        CampaignOffer primary = campaignOfferRepository.saveAndFlush(
                CampaignOffer.createPrimary(workspace.getId(), campaign.getId(), offer.getId(), "US"));
        assertEquals(offer.getId(), primary.getOfferId());

        AdGroup mainGroup = adGroupRepository.saveAndFlush(
                AdGroup.create(workspace.getId(), campaign.getId(), "Main group"));
        Ad ad = adRepository.saveAndFlush(
                Ad.create(workspace.getId(), campaign.getId(), mainGroup.getId(), "Ad one", null));

        Placement placement = placementRepository.saveAndFlush(Placement.create(
                workspace.getId(), campaign.getId(), googleAdsSourceId, "Google Search - brand",
                PlacementType.SEARCH, null, "US"));

        TrackingLink link = trackingLinkRepository.saveAndFlush(TrackingLink.create(
                workspace.getId(), campaign.getId(), offer.getId(), placement.getId(), googleAdsSourceId,
                "https://brand.example/landing", "google", "cpc", "brand-us", null, null, "Ab12Cd34", null));
        assertEquals("Ab12Cd34", link.getShortCode());

        tagRepository.save(CampaignTag.create(workspace.getId(), campaign.getId(), "Brand"));
        tagRepository.save(CampaignTag.create(workspace.getId(), campaign.getId(), "us"));

        CampaignAdMapping campaignMapping = mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", "1234567890", "111", "", "", campaign.getId(), null, null,
                offer.getId(), "US"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", "1234567890", "111", "222", "", campaign.getId(),
                mainGroup.getId(), null, offer.getId(), "US"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", "1234567890", "111", "222", "333", campaign.getId(),
                mainGroup.getId(), ad.getId(), offer.getId(), "US"));
        assertEquals(1, messageCount("SELECT COUNT(*) FROM campaign_ad_mappings WHERE external_adgroup_id = '' AND campaign_id = ?", campaign.getId()));
        assertEquals(3, messageCount("SELECT COUNT(*) FROM campaign_ad_mappings WHERE campaign_id = ?", campaign.getId()));

        LaunchTask task = launchTaskRepository.saveAndFlush(LaunchTask.create(
                workspace.getId(), campaign.getId(), mainGroup.getId(), null, "GOOGLE_ADS", account.getId(),
                LaunchTaskAction.CREATE_CAMPAIGN,
                Map.of("campaignId", campaign.getId().toString(), "customerId", "1234567890"),
                "b".repeat(64), null));
        assertEquals(LaunchTaskStatus.QUEUED, task.getStatus());
        assertEquals("1234567890", task.getPayload().get("customerId"));
        assertNull(task.getApprovalId());
        assertNull(task.getDecisionId());

        LaunchTaskResult result = launchTaskResultRepository.save(LaunchTaskResult.create(
                workspace.getId(), task.getId(), "1234567890", "111",
                List.of(Map.of("adGroupId", mainGroup.getId().toString(), "externalAdGroupId", "222")),
                List.of(Map.of("adId", ad.getId().toString(), "externalAdId", "333")),
                "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&subid={campaignid}_1234567890&sub2id={adgroupid}_{gclid}&url={lpurl}",
                Map.of("action", "CREATE_CAMPAIGN"), Map.of("httpStatus", 200), 200, null, null, "e".repeat(64),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:02Z")));
        LaunchTaskResult loaded = launchTaskResultRepository.findByWorkspaceIdAndTaskId(workspace.getId(), task.getId()).orElseThrow();
        assertEquals(1, loaded.getExternalAdgroupIds().size());
        assertEquals("111", loaded.getExternalCampaignId());
        assertEquals(200, loaded.getHttpStatus());
        assertTrue(loaded.getTrackingTemplate().contains("subid={campaignid}_1234567890"));
        assertFalse(loaded.getTrackingTemplate().contains("{customerId}"));

        Campaign reloaded = campaignRepository.findByIdAndWorkspaceId(campaign.getId(), workspace.getId()).orElseThrow();
        assertEquals("brand-us", reloaded.getCode());
        assertEquals(CampaignStatus.DRAFT, reloaded.getStatus());
        assertNotNull(campaignMapping.getId());
    }

    @Test
    void enforcesUniqueKeysAndChecks() {
        TrafficSourceAccount account = newAccount(workspace);
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone)
                VALUES (?, 'GOOGLE_ADS', ?, 'dup', 'USD', 'UTC')
                """, workspace.getId(), account.getExternalAccountId()));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone)
                VALUES (?, 'GOOGLE_ADS', 'not-digits', 'bad', 'USD', 'UTC')
                """, workspace.getId()));

        Campaign campaign = newCampaign("dup-code");
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaigns (workspace_id, traffic_source_id, offer_id, name, code, country)
                VALUES (?, ?, ?, 'Dup', 'dup-code', 'US')
                """, workspace.getId(), googleAdsSourceId, offer.getId()));

        AdGroup group = adGroupRepository.saveAndFlush(AdGroup.create(workspace.getId(), campaign.getId(), "Main"));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO ad_groups (workspace_id, campaign_id, name) VALUES (?, ?, 'Main')
                """, workspace.getId(), campaign.getId()));

        campaignOfferRepository.saveAndFlush(
                CampaignOffer.createPrimary(workspace.getId(), campaign.getId(), offer.getId(), "US"));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaign_offers (workspace_id, campaign_id, offer_id, role, status)
                VALUES (?, ?, ?, 'PRIMARY', 'ACTIVE')
                """, workspace.getId(), campaign.getId(), otherOffer.getId()));

        String digest = "c".repeat(64);
        LaunchTask task = launchTaskRepository.saveAndFlush(LaunchTask.create(
                workspace.getId(), campaign.getId(), group.getId(), null, "GOOGLE_ADS", account.getId(),
                LaunchTaskAction.CREATE_CAMPAIGN, Map.of(), digest, null));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO launch_tasks (workspace_id, campaign_id, traffic_source, action, payload_digest)
                VALUES (?, ?, 'GOOGLE_ADS', 'CREATE_CAMPAIGN', ?)
                """, workspace.getId(), campaign.getId(), digest));
        assertTrue(launchTaskRepository.existsByWorkspaceIdAndCampaignIdAndActionAndPayloadDigestAndStatusIn(
                workspace.getId(), campaign.getId(), LaunchTaskAction.CREATE_CAMPAIGN, digest,
                List.of(com.affiliateos.backend.campaign.domain.LaunchTaskStatus.QUEUED)));
        assertNotNull(task.getId());

        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaign_tags (workspace_id, campaign_id, tag) VALUES (?, ?, 'Bad Tag')
                """, workspace.getId(), campaign.getId()));
    }

    @Test
    void enforcesCompositeTenantForeignKeys() {
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaigns (workspace_id, traffic_source_id, offer_id, name, code, country)
                VALUES (?, ?, ?, 'Cross ws offer', ?, 'US')
                """, workspace.getId(), googleAdsSourceId, otherOffer.getId(), "cross-ws-" + UUID.randomUUID()));

        Campaign campaign = newCampaign("own-offer");
        Campaign otherCampaign = campaignRepository.saveAndFlush(Campaign.create(
                otherWorkspace.getId(), googleAdsSourceId, otherOffer.getId(), "Other campaign",
                "other-campaign", null, "US", null, null, null, TargetType.NONE, null, null, null,
                null, null, null));
        AdGroup group = adGroupRepository.saveAndFlush(AdGroup.create(workspace.getId(), campaign.getId(), "Main"));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id,
                    external_campaign_id, external_adgroup_id, campaign_id, adgroup_id, offer_id, country)
                VALUES (?, 'GOOGLE_ADS', '1234567890', '111', '222', ?, ?, ?, 'US')
                """, workspace.getId(), campaign.getId(), group.getId(), otherOffer.getId()));
        // ad must belong to an adgroup of the same campaign (V18 composite FK)
        AdGroup otherGroup = adGroupRepository.saveAndFlush(
                AdGroup.create(workspace.getId(), campaign.getId(), "Other group"));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO ads (workspace_id, campaign_id, adgroup_id, name)
                VALUES (?, ?, ?, 'Cross campaign ad')
                """, workspace.getId(), otherCampaign.getId(), otherGroup.getId()));
        // ad-level mapping requires an adgroup-level mapping (V18 CHECK)
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id,
                    external_campaign_id, external_adgroup_id, external_ad_id, campaign_id, offer_id, country)
                VALUES (?, 'GOOGLE_ADS', '1234567890', '111', '', '333', ?, ?, 'US')
                """, workspace.getId(), campaign.getId(), offer.getId()));
        // GOOGLE_ADS external account must be digits (V18 CHECK)
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id,
                    external_campaign_id, external_adgroup_id, campaign_id, offer_id, country)
                VALUES (?, 'GOOGLE_ADS', 'abc-123', '111', '', ?, ?, 'US')
                """, workspace.getId(), campaign.getId(), offer.getId()));

        TrafficSourceAccount otherAccount = newAccount(otherWorkspace);
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO launch_tasks (workspace_id, campaign_id, traffic_source, traffic_source_account_id, action, payload_digest)
                VALUES (?, ?, 'GOOGLE_ADS', ?, 'PAUSE', ?)
                """, workspace.getId(), campaign.getId(), otherAccount.getId(), "d".repeat(64)));

        assertNotNull(otherCampaign.getId());
        // owned mapping works
        TrafficSourceAccount ownAccount = newAccount(workspace);
        LaunchTask task = launchTaskRepository.saveAndFlush(LaunchTask.create(
                workspace.getId(), campaign.getId(), group.getId(), null, "GOOGLE_ADS", ownAccount.getId(),
                LaunchTaskAction.PAUSE, Map.of(), "f".repeat(64), null));
        assertNotNull(task.getId());
    }

    @Test
    void launchTaskResultIsUniquePerTaskAndImmutableShape() {
        TrafficSourceAccount account = newAccount(workspace);
        Campaign campaign = newCampaign("result-unique");
        LaunchTask task = launchTaskRepository.saveAndFlush(LaunchTask.create(
                workspace.getId(), campaign.getId(), null, null, "GOOGLE_ADS", account.getId(),
                LaunchTaskAction.CREATE_CAMPAIGN, Map.of(), "1".repeat(64), null));
        launchTaskResultRepository.save(LaunchTaskResult.create(
                workspace.getId(), task.getId(), account.getExternalAccountId(), "111", List.of(), List.of(),
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2",
                Map.of(), Map.of(), 200, null, null, null, null, null));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
                INSERT INTO launch_task_results (workspace_id, task_id, external_account_id)
                VALUES (?, ?, '1234567890')
                """, workspace.getId(), task.getId()));
        assertTrue(launchTaskResultRepository.existsByWorkspaceIdAndTaskId(workspace.getId(), task.getId()));
    }

    private int messageCount(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
