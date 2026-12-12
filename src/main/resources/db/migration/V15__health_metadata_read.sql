-- Allow the least-privilege runtime role to expose the active schema version in /api/health.
-- This contains migration metadata only; no credentials or application rows.
GRANT SELECT ON public.flyway_schema_history TO uhims_app;
