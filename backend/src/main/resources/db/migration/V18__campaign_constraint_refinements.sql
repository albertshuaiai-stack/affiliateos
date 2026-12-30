-- ============================================================
-- V18: 4.4.1 review follow-ups (P2-2/P2-3). V17 is NOT modified (Flyway checksum).
-- - workspace-scoped unique keys for ad_groups/ads/placements/campaign_tags
--   (tracking_links.short_code stays globally unique by design; documented exception)
-- - ads must reference an adgroup that belongs to the same campaign
-- - mapping: ad-level mapping requires an adgroup-level mapping; GOOGLE_ADS account digits
-- ============================================================

ALTER TABLE ad_groups DROP CONSTRAINT uk_ad_groups_campaign_name;
ALTER TABLE ad_groups ADD CONSTRAINT uk_ad_groups_ws_campaign_name UNIQUE (workspace_id, campaign_id, name);
ALTER TABLE ad_groups ADD CONSTRAINT uk_ad_groups_id_campaign_workspace UNIQUE (id, campaign_id, workspace_id);

ALTER TABLE ads DROP CONSTRAINT uk_ads_adgroup_name;
ALTER TABLE ads ADD CONSTRAINT uk_ads_ws_adgroup_name UNIQUE (workspace_id, adgroup_id, name);
ALTER TABLE ads DROP CONSTRAINT fk_ads_adgroup_workspace;
ALTER TABLE ads ADD CONSTRAINT fk_ads_adgroup_campaign_workspace
    FOREIGN KEY (adgroup_id, campaign_id, workspace_id)
    REFERENCES ad_groups (id, campaign_id, workspace_id) ON DELETE RESTRICT;

ALTER TABLE placements DROP CONSTRAINT uk_placements_campaign_name;
ALTER TABLE placements ADD CONSTRAINT uk_placements_ws_campaign_name UNIQUE (workspace_id, campaign_id, name);

ALTER TABLE campaign_tags DROP CONSTRAINT uk_campaign_tags_campaign_tag;
ALTER TABLE campaign_tags ADD CONSTRAINT uk_campaign_tags_ws_campaign_tag UNIQUE (workspace_id, campaign_id, tag);

ALTER TABLE campaign_ad_mappings
    ADD CONSTRAINT ck_campaign_ad_mappings_ad_requires_adgroup
        CHECK (external_ad_id = '' OR external_adgroup_id <> '');

ALTER TABLE campaign_ad_mappings
    ADD CONSTRAINT ck_campaign_ad_mappings_google_account
        CHECK (traffic_source <> 'GOOGLE_ADS' OR external_account_id ~ '^[0-9]{4,33}$');
