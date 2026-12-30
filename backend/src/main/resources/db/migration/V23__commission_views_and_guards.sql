-- ============================================================
-- V23: 4.7 commission_facts read view + append-only/immutability DB guards (P0-03).
-- Append-only (no UPDATE/DELETE): commission_platform_observations, commission_transactions,
-- commission_status_history, settlement_status_history, payout_status_history.
-- Guarded partial updates: commission_adjustments (PENDING -> terminal only, core fields frozen),
-- settlements (expected/tx count frozen after OPEN), settlement_items (ACTIVE -> VOIDED only),
-- payout_records (money/paid_at frozen; RECORDED -> VOIDED only; no DELETE).
-- ============================================================

CREATE VIEW commission_facts AS
SELECT id, workspace_id, conversion_id, offer_id, campaign_id, network_account_id,
       amount, currency, status, metric_date, occurred_at, approved_at, reversed_at,
       adjustment_approved_amount, reversed_amount
FROM commission_current_state;

CREATE FUNCTION commission_forbid_append_only_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'append-only table % does not allow %', TG_TABLE_NAME, TG_OP
        USING ERRCODE = '55000';
END
$$;

CREATE TRIGGER trg_commission_obs_append_only BEFORE UPDATE OR DELETE ON commission_platform_observations
    FOR EACH ROW EXECUTE FUNCTION commission_forbid_append_only_mutation();
CREATE TRIGGER trg_commission_tx_append_only BEFORE UPDATE OR DELETE ON commission_transactions
    FOR EACH ROW EXECUTE FUNCTION commission_forbid_append_only_mutation();
CREATE TRIGGER trg_commission_status_hist_append_only BEFORE UPDATE OR DELETE ON commission_status_history
    FOR EACH ROW EXECUTE FUNCTION commission_forbid_append_only_mutation();
CREATE TRIGGER trg_settlement_status_hist_append_only BEFORE UPDATE OR DELETE ON settlement_status_history
    FOR EACH ROW EXECUTE FUNCTION commission_forbid_append_only_mutation();
CREATE TRIGGER trg_payout_status_hist_append_only BEFORE UPDATE OR DELETE ON payout_status_history
    FOR EACH ROW EXECUTE FUNCTION commission_forbid_append_only_mutation();

CREATE FUNCTION commission_guard_adjustment() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'commission_adjustments cannot be deleted' USING ERRCODE = '55000';
    END IF;
    IF OLD.status <> 'PENDING' THEN
        RAISE EXCEPTION 'commission_adjustments is terminal and cannot be modified' USING ERRCODE = '55000';
    END IF;
    IF NEW.workspace_id <> OLD.workspace_id OR NEW.conversion_id <> OLD.conversion_id
       OR NEW.target_entry_id <> OLD.target_entry_id OR NEW.kind <> OLD.kind
       OR NEW.amount <> OLD.amount OR NEW.currency <> OLD.currency OR NEW.reason <> OLD.reason
       OR NEW.requested_by <> OLD.requested_by OR NEW.requested_at <> OLD.requested_at
       OR COALESCE(NEW.idempotency_key, '') <> COALESCE(OLD.idempotency_key, '') THEN
        RAISE EXCEPTION 'commission_adjustments request fields are immutable' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER trg_commission_adj_guard BEFORE UPDATE OR DELETE ON commission_adjustments
    FOR EACH ROW EXECUTE FUNCTION commission_guard_adjustment();

CREATE FUNCTION commission_guard_settlement() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'settlements cannot be deleted' USING ERRCODE = '55000';
    END IF;
    IF OLD.status <> 'DRAFT' AND (NEW.expected_amount <> OLD.expected_amount
        OR NEW.transaction_count <> OLD.transaction_count
        OR NEW.network_account_id <> OLD.network_account_id OR NEW.currency <> OLD.currency
        OR NEW.period_start <> OLD.period_start OR NEW.period_end <> OLD.period_end) THEN
        RAISE EXCEPTION 'settlements expected amount/count and period are frozen after OPEN' USING ERRCODE = '55000';
    END IF;
    IF OLD.status IN ('CLOSED','VOIDED') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'settlements is terminal and cannot change status' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER trg_settlements_guard BEFORE UPDATE OR DELETE ON settlements
    FOR EACH ROW EXECUTE FUNCTION commission_guard_settlement();

CREATE FUNCTION commission_guard_settlement_item() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'settlement_items cannot be deleted' USING ERRCODE = '55000';
    END IF;
    IF OLD.status = 'VOIDED' THEN
        RAISE EXCEPTION 'settlement_items is terminal' USING ERRCODE = '55000';
    END IF;
    IF NEW.status NOT IN ('ACTIVE','VOIDED') OR NEW.workspace_id <> OLD.workspace_id
       OR NEW.settlement_id <> OLD.settlement_id OR NEW.entry_id <> OLD.entry_id
       OR NEW.amount_snapshot <> OLD.amount_snapshot OR NEW.currency <> OLD.currency
       OR NEW.metric_date <> OLD.metric_date THEN
        RAISE EXCEPTION 'settlement_items only allows ACTIVE -> VOIDED' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER trg_settlement_items_guard BEFORE UPDATE OR DELETE ON settlement_items
    FOR EACH ROW EXECUTE FUNCTION commission_guard_settlement_item();

CREATE FUNCTION commission_guard_payout() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'payout_records cannot be deleted' USING ERRCODE = '55000';
    END IF;
    IF OLD.status = 'VOIDED' THEN
        RAISE EXCEPTION 'payout_records is terminal' USING ERRCODE = '55000';
    END IF;
    IF NEW.workspace_id <> OLD.workspace_id OR NEW.settlement_id IS DISTINCT FROM OLD.settlement_id
       OR NEW.network_account_id <> OLD.network_account_id OR NEW.amount <> OLD.amount
       OR NEW.currency <> OLD.currency OR NEW.paid_at <> OLD.paid_at
       OR NEW.created_by IS DISTINCT FROM OLD.created_by OR NEW.created_at <> OLD.created_at
       OR NEW.external_payout_id IS DISTINCT FROM OLD.external_payout_id
       OR NEW.method IS DISTINCT FROM OLD.method OR NEW.reference IS DISTINCT FROM OLD.reference
       OR NEW.note IS DISTINCT FROM OLD.note THEN
        RAISE EXCEPTION 'payout_records money, paid_at and identity fields are immutable' USING ERRCODE = '55000';
    END IF;
    IF NEW.status NOT IN ('RECORDED','VOIDED') THEN
        RAISE EXCEPTION 'payout_records only allows RECORDED -> VOIDED' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER trg_payout_records_guard BEFORE UPDATE OR DELETE ON payout_records
    FOR EACH ROW EXECUTE FUNCTION commission_guard_payout();
