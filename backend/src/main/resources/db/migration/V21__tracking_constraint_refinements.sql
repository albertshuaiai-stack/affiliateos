-- ============================================================
-- V21: 4.6.1 review follow-ups (P1-1 + P2). V19/V20 are NOT modified (Flyway checksum).
-- - attribution_records.internal_ad_id: composite tenant FK -> ads(id, workspace_id)
-- - data_sync_state.last_push_batch_id: composite tenant FK -> google_ads_metric_batches(id, workspace_id)
--   (google_ads_daily_metrics.batch FK is already composite in V19)
-- - customer id / attribution_window CHECKs on conversions + attribution_records (+ customer on reconciliation)
-- - webhook_events: auth failure must not carry raw_payload (one-sided constraint; 32KB size check is in V19)
-- - data_quality_events.details must be a JSON object (4KB size check is in V19)
-- ============================================================

ALTER TABLE attribution_records
    ADD CONSTRAINT fk_attribution_records_internal_ad_ws
        FOREIGN KEY (internal_ad_id, workspace_id) REFERENCES ads (id, workspace_id) ON DELETE RESTRICT;

ALTER TABLE data_sync_state
    ADD CONSTRAINT fk_data_sync_state_last_batch_ws
        FOREIGN KEY (last_push_batch_id, workspace_id)
        REFERENCES google_ads_metric_batches (id, workspace_id) ON DELETE RESTRICT;

ALTER TABLE conversions
    ADD CONSTRAINT ck_conversions_external_account_id CHECK (
        external_account_id IS NULL OR external_account_id = '' OR external_account_id ~ '^[0-9]{4,33}$'),
    ADD CONSTRAINT ck_conversions_google_customer CHECK (
        google_ads_customer_id IS NULL OR google_ads_customer_id ~ '^[0-9]{4,33}$'),
    ADD CONSTRAINT ck_conversions_attribution_window CHECK (attribution_window ~ '^[a-z0-9_-]{1,20}$'),
    ADD CONSTRAINT ck_conversions_attribution_model_version CHECK (attribution_model_version ~ '^[a-z0-9._-]{1,20}$');

ALTER TABLE attribution_records
    ADD CONSTRAINT ck_attribution_records_external_account CHECK (
        external_account_id = '' OR external_account_id ~ '^[0-9]{4,33}$'),
    ADD CONSTRAINT ck_attribution_records_google_customer CHECK (
        google_ads_customer_id IS NULL OR google_ads_customer_id ~ '^[0-9]{4,33}$'),
    ADD CONSTRAINT ck_attribution_records_window CHECK (attribution_window ~ '^[a-z0-9_-]{1,20}$');

ALTER TABLE reconciliation_records
    ADD CONSTRAINT ck_reconciliation_records_google_customer CHECK (google_ads_customer_id ~ '^[0-9]{4,33}$');

ALTER TABLE webhook_events
    ADD CONSTRAINT ck_webhook_events_auth_payload CHECK (auth_result = 'OK' OR raw_payload IS NULL);

ALTER TABLE data_quality_events
    ADD CONSTRAINT ck_data_quality_events_details_object CHECK (details IS NULL OR jsonb_typeof(details) = 'object');
