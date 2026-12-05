-- Replace the placeholder with the exact SUPABASE_DB_USER role name before running.
-- This grants RLS access only to the trusted desktop database role. SQL GRANTs
-- remain the upper bound on operations; the Data API roles receive no policy.
DO $$
DECLARE
  desktop_role name := 'REPLACE_WITH_SUPABASE_DB_USER';
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = desktop_role) THEN
    RAISE EXCEPTION 'The configured desktop database role does not exist';
  END IF;

  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_users_select ON public.users';
  EXECUTE format(
    'CREATE POLICY uhims_desktop_users_select ON public.users FOR SELECT TO %I USING (true)',
    desktop_role);

  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_locations_all ON public.locations';
  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_locations_select ON public.locations';
  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_locations_insert ON public.locations';
  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_locations_update ON public.locations';
  EXECUTE format(
    'CREATE POLICY uhims_desktop_locations_select ON public.locations FOR SELECT TO %I USING (true)',
    desktop_role);
  EXECUTE format(
    'CREATE POLICY uhims_desktop_locations_insert ON public.locations FOR INSERT TO %I WITH CHECK (true)',
    desktop_role);
  EXECUTE format(
    'CREATE POLICY uhims_desktop_locations_update ON public.locations FOR UPDATE TO %I USING (true) WITH CHECK (true)',
    desktop_role);

  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_readings_select ON public.temperature_readings';
  EXECUTE format(
    'CREATE POLICY uhims_desktop_readings_select ON public.temperature_readings FOR SELECT TO %I USING (true)',
    desktop_role);
  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_readings_insert ON public.temperature_readings';
  EXECUTE format(
    'CREATE POLICY uhims_desktop_readings_insert ON public.temperature_readings FOR INSERT TO %I WITH CHECK (true)',
    desktop_role);

  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_reports_select ON public.analysis_reports';
  EXECUTE format(
    'CREATE POLICY uhims_desktop_reports_select ON public.analysis_reports FOR SELECT TO %I USING (true)',
    desktop_role);
  EXECUTE 'DROP POLICY IF EXISTS uhims_desktop_reports_insert ON public.analysis_reports';
  EXECUTE format(
    'CREATE POLICY uhims_desktop_reports_insert ON public.analysis_reports FOR INSERT TO %I WITH CHECK (true)',
    desktop_role);
END $$;
