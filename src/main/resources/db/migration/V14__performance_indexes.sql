-- V14 adds performance indexes for frequently filtered/sorted columns.
-- These are additive and safe to rerun against an existing schema.

CREATE INDEX IF NOT EXISTS idx_temperature_readings_recorded_at
  ON public.temperature_readings(recorded_at);

CREATE INDEX IF NOT EXISTS idx_temperature_readings_source
  ON public.temperature_readings(source);

CREATE INDEX IF NOT EXISTS idx_analysis_reports_generated_at_desc
  ON public.analysis_reports(generated_at DESC);

CREATE INDEX IF NOT EXISTS idx_locations_archived_at
  ON public.locations(archived_at);

ANALYZE public.temperature_readings;
ANALYZE public.analysis_reports;
ANALYZE public.locations;
