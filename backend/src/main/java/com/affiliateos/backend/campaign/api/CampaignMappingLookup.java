package com.affiliateos.backend.campaign.api;

import java.util.List;
import java.util.UUID;

/**
 * Read-only port for external mapping lookups (4.6 attribution reads 4.4
 * campaign_ad_mappings through this contract; never writes).
 */
public interface CampaignMappingLookup {

    /**
     * All mapping rows for one external key (workspace, traffic source, account,
     * external campaign, external adgroup). For a campaign-level lookup pass
     * externalAdgroupId = "" (empty sentinel). Rows with externalAdId != "" are
     * ad-level mappings.
     */
    List<MappingSnapshot> findMappings(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId);

    /**
     * Diagnostic only (CUSTOMER_NOT_MAPPED): whether the same external
     * campaign/adgroup key exists under a DIFFERENT account in this workspace.
     * Must never be used to fall back attribution to another account.
     */
    boolean existsMappingForOtherAccount(
            UUID workspaceId,
            String trafficSource,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAccountId);

    /** ACTIVE mappings of one account (metric completeness expected cells; read-only). */
    List<MappingSnapshot> findActiveMappingsForAccount(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId);

    record MappingSnapshot(
            UUID mappingId,
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            UUID campaignId,
            UUID adgroupId,
            UUID adId,
            UUID offerId,
            String mappingStatus
    ) {
    }
}
