-- ============================================================
-- V13: refine commission_rule_tiers constraints (4.3.4 / audit P2-C, P2-2, P2-7)
-- Scope: make the tier uniqueness workspace-scoped and add a workspace-scoped
-- key on id for future child references. No data backfill required.
-- ============================================================

ALTER TABLE commission_rule_tiers
    DROP CONSTRAINT uk_commission_rule_tiers_order;

ALTER TABLE commission_rule_tiers
    ADD CONSTRAINT uk_commission_rule_tiers_ws_rule_order
        UNIQUE (workspace_id, rule_id, tier_order);

ALTER TABLE commission_rule_tiers
    ADD CONSTRAINT uk_commission_rule_tiers_id_workspace
        UNIQUE (id, workspace_id);
