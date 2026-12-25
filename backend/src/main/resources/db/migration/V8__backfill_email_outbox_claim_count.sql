-- ============================================================
-- V8: Backfill Historical Email Outbox Claim Counts
-- ============================================================

-- In the legacy state model, attempt_count was incremented
-- whenever a PENDING message entered PROCESSING.
--
-- Therefore, both PENDING and PROCESSING rows may have
-- historical claim attempts. V7 only backfilled PROCESSING
-- rows, so this migration completes the backfill for all rows.
--
-- delivery_attempt_count remains zero because no provider
-- delivery attempts were tracked by the legacy implementation.

UPDATE email_outbox
SET claim_count = attempt_count;
