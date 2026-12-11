-- Traceable PDF snapshots and a database backstop for localhost API mutations.
-- The API sets uhims.api_role on every pooled connection. Analyst sessions use
-- "analyst" and therefore fail these policies even if a service guard is missed.

ALTER TABLE public.analysis_reports
  ADD COLUMN IF NOT EXISTS pdf_path TEXT,
  ADD COLUMN IF NOT EXISTS pdf_sha256 TEXT,
  ADD COLUMN IF NOT EXISTS weights_json JSONB,
  ADD COLUMN IF NOT EXISTS provenance_json JSONB;

GRANT UPDATE (archived_at) ON public.locations TO uhims_app;

DROP POLICY IF EXISTS uhims_runtime_locations_update ON public.locations;
DROP POLICY IF EXISTS uhims_runtime_readings_insert ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_runtime_reports_insert ON public.analysis_reports;

CREATE POLICY uhims_runtime_locations_update ON public.locations
  FOR UPDATE TO uhims_app
  USING (coalesce(current_setting('uhims.api_role', true), '') = 'admin')
  WITH CHECK (coalesce(current_setting('uhims.api_role', true), '') = 'admin');
CREATE POLICY uhims_runtime_readings_insert ON public.temperature_readings
  FOR INSERT TO uhims_app
  WITH CHECK (coalesce(current_setting('uhims.api_role', true), '') = 'admin');
CREATE POLICY uhims_runtime_reports_insert ON public.analysis_reports
  FOR INSERT TO uhims_app
  WITH CHECK (coalesce(current_setting('uhims.api_role', true), '') = 'admin');
