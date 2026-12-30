-- ============================================================
-- V46: Phase 4.8 AI Agent Platform - permissions/roles + tool registry + action policies
-- Permissions (X-03): ai:read (O/A/M), ai:manage (O/A), ai:run (O/A/M), ai:approve (O/A).
--   Decision domain requires ai:approve (ai:read does NOT grant Decision access).
-- Tools (X-05): agent_tools = the single tool registry. Tool codes and
--   action_type names are two namespaces: action_policies.tool_code maps an
--   action to its execution tool (e.g. campaign.budget.update -> campaign.update_budget).
-- Policies (P0-05 §2.2): conservative defaults, policy_version 'v1'.
-- Not seeded here on purpose: model_pricing (prices pending Q4/Q14) and
--   system prompt_versions (no system user exists yet; see design checklist G14).
-- ============================================================

-- ------------------------------------------------------------
-- Permissions
-- ------------------------------------------------------------
INSERT INTO permissions (code, name, description)
VALUES
    ('ai:read', 'Read AI Agents',
     'View agents, prompts, tools, agent tasks, runs, traces, approvals and usage'),
    ('ai:manage', 'Manage AI Agents',
     'Create, update, publish and archive agents, prompts and agent versions'),
    ('ai:run', 'Run AI Agents',
     'Create, pause, resume, cancel and retry agent tasks'),
    ('ai:approve', 'Approve AI Decisions',
     'Approve or reject approvals and read, execute and evaluate AI decisions')
ON CONFLICT (code) DO NOTHING;

-- OWNER and ADMIN receive all four ai permissions.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code IN ('ai:read', 'ai:manage', 'ai:run', 'ai:approve')
ON CONFLICT DO NOTHING;

-- MEMBER receives read + run only (never manage/approve; no Decision domain access).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'MEMBER'
  AND p.code IN ('ai:read', 'ai:run')
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- agent_tools seed (X-05 tool list). input_schema is a permissive placeholder
-- until the real handler schemas are registered with the tool gateway (4.8.4);
-- handler_key equals the tool code and is never exposed to the model.
-- HIGH_RISK_WRITE tools stay in the registry as Decision execution tools: they
-- are NOT callable from a Run (Java gateway returns 403, P0-05 B8).
-- ------------------------------------------------------------
INSERT INTO agent_tools
    (code, name, description, risk_level, side_effect, requires_approval, input_schema, output_schema, handler_key)
VALUES
    ('content.create_draft_version', 'Create Content Draft Version',
     'PREPARE tool (4.5): creates a DRAFT content version only; never publishes externally',
     'MEDIUM', 'WRITE', false, '{"type":"object"}'::jsonb, NULL, 'content.create_draft_version'),
    ('content.get_asset_context', 'Get Content Asset Context',
     'READ tool (4.5): template structure / offer / project / language / channel context',
     'LOW', 'READ', false, '{"type":"object"}'::jsonb, NULL, 'content.get_asset_context'),
    ('analytics.get_overview', 'Get Analytics Overview',
     'READ tool (4.10): overview metrics',
     'LOW', 'READ', false, '{"type":"object"}'::jsonb, NULL, 'analytics.get_overview'),
    ('analytics.get_performance', 'Get Analytics Performance',
     'READ tool (4.10): performance metrics',
     'LOW', 'READ', false, '{"type":"object"}'::jsonb, NULL, 'analytics.get_performance'),
    ('analytics.get_revenue', 'Get Analytics Revenue',
     'READ tool (4.10): revenue metrics',
     'LOW', 'READ', false, '{"type":"object"}'::jsonb, NULL, 'analytics.get_revenue'),
    ('affiliate.get_offer', 'Get Affiliate Offer',
     'READ tool (4.3): one offer',
     'LOW', 'READ', false, '{"type":"object"}'::jsonb, NULL, 'affiliate.get_offer'),
    ('affiliate.list_offers', 'List Affiliate Offers',
     'READ tool (4.3): offers',
     'LOW', 'READ', false, '{"type":"object"}'::jsonb, NULL, 'affiliate.list_offers'),
    ('campaign.update_budget', 'Update Campaign Budget',
     'HIGH_RISK_WRITE action tool (4.4): never callable from a Run; requires Decision + approval',
     'HIGH', 'WRITE', true, '{"type":"object"}'::jsonb, NULL, 'campaign.update_budget'),
    ('campaign.update_status', 'Update Campaign Status',
     'HIGH_RISK_WRITE action tool (4.4): never callable from a Run; requires Decision + approval',
     'HIGH', 'WRITE', true, '{"type":"object"}'::jsonb, NULL, 'campaign.update_status')
ON CONFLICT (code) DO NOTHING;

-- ------------------------------------------------------------
-- action_policies seed (approval policy §2.2; conservative defaults)
-- approver_roles: FINANCIAL_ACTION -> ["OWNER"]; HIGH_RISK_WRITE -> ["OWNER","ADMIN"].
-- max_autonomy / thresholds remain pending P-Q2: keys are present only where the
-- policy text names a default (bulk keyword update batch_max=20 / 24h window).
-- action_type names follow the approval policy; the final cross-module list is
-- owned by review (小审) against 4.4/4.7/4.12 - future changes are seed-data only.
-- ------------------------------------------------------------
INSERT INTO action_policies
    (action_type, module, operation_class, requires_approval, approver_roles, financial,
     budget_implied, max_autonomy, requires_budget_check, reversible, tool_code, policy_version, description)
VALUES
    ('campaign.launch', '4.4', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, false, NULL, 'v1', 'Campaign launch (external effect)'),
    ('campaign.activate', '4.4', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, false, NULL, 'v1', 'Activate a real campaign'),
    ('campaign.budget.increase', '4.4', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     true, NULL, true, true, 'campaign.update_budget', 'v1', 'Increase campaign budget (budget impact required)'),
    ('campaign.budget.update', '4.4', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     true, NULL, true, true, 'campaign.update_budget', 'v1', 'Update campaign budget (budget impact required)'),
    ('campaign.ad.publish', '4.4', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, false, NULL, 'v1', 'Publish a real ad'),
    ('ad.launch', '4.4', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, false, NULL, 'v1', 'Launch a real ad'),
    ('campaign.keywords.bulk_update', '4.4', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, '{"batch_max":20,"window_hours":24}'::jsonb, false, true, NULL, 'v1',
     'Bulk keyword update (thresholds pending P-Q2; above threshold requires approval)'),
    ('campaign.status.change', '4.4', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, true, 'campaign.update_status', 'v1', 'Pause / resume / archive a real campaign'),
    ('account.config.update', 'OTHER', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, true, NULL, 'v1', 'Important account configuration change (4.4/4.3/4.12)'),
    ('affiliate.credential.set', '4.3', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, true, NULL, 'v1', 'Set an affiliate network credential (AI/automation path)'),
    ('affiliate.credential.rotate', '4.3', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, true, NULL, 'v1', 'Rotate an affiliate network credential (AI/automation path)'),
    ('affiliate.credential.revoke', '4.3', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, true, NULL, 'v1', 'Revoke an affiliate network credential (AI/automation path)'),
    ('commission.adjustment.create', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Manual commission adjustment (4.7)'),
    ('commission.adjustment.approve', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Approve a manual commission adjustment (4.7)'),
    ('commission.adjustment.reverse', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Reverse a commission adjustment (4.7)'),
    ('commission.settlement.create', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, true, NULL, 'v1', 'Create a commission settlement (4.7)'),
    ('commission.settlement.close', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, true, NULL, 'v1', 'Close a commission settlement (4.7)'),
    ('payout.record', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Record a payout (4.7; no real payment)'),
    ('payout.void', '4.7', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Void a payout record (4.7)'),
    ('content.publish.external', '4.5', 'HIGH_RISK_WRITE', true, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, false, NULL, 'v1', 'Publish content externally (P2-02 DEFERRED; future)'),
    ('billing.plan.change', '4.12', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, true, NULL, 'v1', 'Change billing plan (P2-01 DEFERRED; future)'),
    ('billing.refund', '4.12', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Billing refund (P2-01 DEFERRED; future)'),
    ('billing.credit', '4.12', 'FINANCIAL_ACTION', true, '["OWNER"]'::jsonb, true,
     false, NULL, false, false, NULL, 'v1', 'Billing credit (P2-01 DEFERRED; future)'),
    ('content.create_draft_version', '4.5', 'PREPARE', false, '["OWNER","ADMIN"]'::jsonb, false,
     false, NULL, false, true, 'content.create_draft_version', 'v1',
     'PREPARE action: create a content draft version only (no approval, run-safe tool)')
ON CONFLICT (action_type) DO NOTHING;
