-- V12 establishes the runtime JavaFX application database role.
--
-- uhims_app is a LOGIN role used by the JavaFX connection pool for normal
-- reads and for admin-initiated writes. Its password is supplied at runtime
-- through UHIMS_DB_PASSWORD / UHIMS_APP_DB_PASSWORD (kept in sync in .env)
-- and is set by the container init script; it is never stored in this migration.
--
-- Privileges are least-privilege: read all analysis tables, insert readings
-- and reports. Admin-only write enforcement is applied at the service layer
-- (AuthService.requireAdmin). The runtime role can read BCrypt account rows for
-- interactive sign-in, but cannot insert, update, or delete users. Provisioning
-- remains owner-only. Public users' password hashes are never exposed by the
-- localhost JSON API.

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'uhims_app') THEN
    CREATE ROLE uhims_app NOLOGIN;
  END IF;
  ALTER ROLE uhims_app LOGIN;
END
$$;

GRANT USAGE ON SCHEMA public, extensions TO uhims_app;

GRANT SELECT ON public.locations, public.temperature_readings, public.analysis_reports TO uhims_app;
GRANT SELECT ON public.users TO uhims_app;
GRANT INSERT ON public.temperature_readings, public.analysis_reports TO uhims_app;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO uhims_app;
GRANT USAGE ON TYPE
  public.location_area_type, public.reading_time_slot, public.reading_source
  TO uhims_app;

-- Row-level security is enabled on all tables by V4/V11. Without an explicit
-- policy uhims_app would see zero rows despite table grants.
DROP POLICY IF EXISTS uhims_runtime_users_select ON public.users;
DROP POLICY IF EXISTS uhims_runtime_locations_select ON public.locations;
DROP POLICY IF EXISTS uhims_runtime_readings_select ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_runtime_readings_insert ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_runtime_reports_select ON public.analysis_reports;
DROP POLICY IF EXISTS uhims_runtime_reports_insert ON public.analysis_reports;

CREATE POLICY uhims_runtime_users_select ON public.users
  FOR SELECT TO uhims_app USING (true);
CREATE POLICY uhims_runtime_locations_select ON public.locations
  FOR SELECT TO uhims_app USING (true);
CREATE POLICY uhims_runtime_readings_select ON public.temperature_readings
  FOR SELECT TO uhims_app USING (true);
CREATE POLICY uhims_runtime_readings_insert ON public.temperature_readings
  FOR INSERT TO uhims_app WITH CHECK (true);
CREATE POLICY uhims_runtime_reports_select ON public.analysis_reports
  FOR SELECT TO uhims_app USING (true);
CREATE POLICY uhims_runtime_reports_insert ON public.analysis_reports
  FOR INSERT TO uhims_app WITH CHECK (true);
