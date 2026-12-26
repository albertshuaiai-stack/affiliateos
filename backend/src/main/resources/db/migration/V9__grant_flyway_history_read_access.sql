-- ============================================================
-- V9: Grant Read-Only Access to Flyway Schema History
-- ============================================================

GRANT SELECT ON TABLE public.flyway_schema_history TO affiliateos_app;
