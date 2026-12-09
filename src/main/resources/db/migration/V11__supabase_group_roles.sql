-- Supabase-safe group roles. This migration is additive to V1-V10 and may be
-- rerun safely against a database whose global role objects already exist.
DO $block$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'uhims_analyst') THEN
    CREATE ROLE uhims_analyst NOLOGIN;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'uhims_admin') THEN
    CREATE ROLE uhims_admin NOLOGIN;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'uhims_api') THEN
    EXECUTE format('CREATE SCHEMA uhims_api AUTHORIZATION %I', current_user);
  END IF;
END
$block$;

GRANT uhims_analyst TO uhims_admin;
DO $block$
BEGIN
  EXECUTE format(
    'GRANT uhims_analyst, uhims_admin TO %I WITH ADMIN OPTION', current_user
  );
END
$block$;

REVOKE ALL ON SCHEMA uhims_api FROM PUBLIC;
REVOKE ALL ON SCHEMA uhims_api FROM uhims_analyst, uhims_admin;
DO $block$
DECLARE grantee_name TEXT;
BEGIN
  FOREACH grantee_name IN ARRAY ARRAY['anon', 'authenticated', 'service_role'] LOOP
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = grantee_name) THEN
      EXECUTE format('REVOKE ALL ON SCHEMA uhims_api FROM %I', grantee_name);
    END IF;
  END LOOP;
END
$block$;

-- Remove V8/V9 desktop access paths before applying group-scoped policies.
DROP POLICY IF EXISTS uhims_desktop_users_select ON public.users;
DROP POLICY IF EXISTS uhims_desktop_users_insert ON public.users;
DROP POLICY IF EXISTS uhims_desktop_locations_select ON public.locations;
DROP POLICY IF EXISTS uhims_desktop_locations_insert ON public.locations;
DROP POLICY IF EXISTS uhims_desktop_locations_update ON public.locations;
DROP POLICY IF EXISTS uhims_desktop_readings_select ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_desktop_readings_insert ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_desktop_reports_select ON public.analysis_reports;
DROP POLICY IF EXISTS uhims_desktop_reports_insert ON public.analysis_reports;

ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.temperature_readings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.analysis_reports ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_log ENABLE ROW LEVEL SECURITY;
DO $block$
DECLARE owned_table RECORD;
BEGIN
  FOR owned_table IN
    SELECT n.nspname, c.relname
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public'
      AND c.relkind IN ('r', 'p')
      AND c.relowner = (SELECT oid FROM pg_roles WHERE rolname = current_user)
      -- Flyway holds this table while applying the migration.
      AND c.relname <> 'flyway_schema_history'
  LOOP
    EXECUTE format(
      'ALTER TABLE %I.%I ENABLE ROW LEVEL SECURITY', owned_table.nspname, owned_table.relname
    );
  END LOOP;
END
$block$;

-- Public-facing Supabase roles receive no direct grants on project objects.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM PUBLIC;
REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM PUBLIC;
REVOKE ALL PRIVILEGES ON ALL FUNCTIONS IN SCHEMA public FROM PUBLIC;
DO $block$
DECLARE grantee_name TEXT;
BEGIN
  EXECUTE format(
    'ALTER DEFAULT PRIVILEGES FOR ROLE %I REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC',
    current_user
  );
  FOREACH grantee_name IN ARRAY ARRAY['anon', 'authenticated', 'service_role'] LOOP
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = grantee_name) THEN
      EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I REVOKE ALL ON TABLES FROM %I',
        current_user,
        grantee_name
      );
      EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I REVOKE ALL ON SEQUENCES FROM %I',
        current_user,
        grantee_name
      );
      EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I REVOKE ALL ON FUNCTIONS FROM %I',
        current_user,
        grantee_name
      );
      EXECUTE format(
        'REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM %I', grantee_name
      );
      EXECUTE format(
        'REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM %I', grantee_name
      );
      EXECUTE format(
        'REVOKE ALL PRIVILEGES ON ALL FUNCTIONS IN SCHEMA public FROM %I', grantee_name
      );
      EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public REVOKE ALL ON TABLES FROM %I',
        current_user,
        grantee_name
      );
      EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public REVOKE ALL ON SEQUENCES FROM %I',
        current_user,
        grantee_name
      );
      EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public REVOKE ALL ON FUNCTIONS FROM %I',
        current_user,
        grantee_name
      );
    END IF;
  END LOOP;
END
$block$;

-- Revoke all former single-role privileges; retain the role as NOLOGIN so it
-- cannot accidentally remain an application authentication path.
DO $block$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'uhims_app') THEN
    REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM uhims_app;
    REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM uhims_app;
    REVOKE ALL PRIVILEGES ON ALL FUNCTIONS IN SCHEMA public FROM uhims_app;
    REVOKE USAGE ON TYPE
      public.location_area_type, public.reading_time_slot, public.reading_source
      FROM uhims_app;
    REVOKE ALL ON SCHEMA public, extensions FROM uhims_app;
    ALTER ROLE uhims_app NOLOGIN;
  END IF;
END
$block$;

-- The legacy BCrypt user table must be inaccessible, including to API roles.
REVOKE ALL PRIVILEGES ON public.users
  FROM PUBLIC, uhims_analyst, uhims_admin;
DO $block$
DECLARE grantee_name TEXT;
BEGIN
  FOREACH grantee_name IN ARRAY ARRAY['anon', 'authenticated', 'service_role', 'uhims_app'] LOOP
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = grantee_name) THEN
      EXECUTE format('REVOKE ALL PRIVILEGES ON public.users FROM %I', grantee_name);
    END IF;
  END LOOP;
END
$block$;

-- Reset any inherited/direct grants on application tables, then apply least
-- privilege: analyst reads; admin writes only locations/readings/reports.
REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM uhims_analyst, uhims_admin;
REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM uhims_analyst, uhims_admin;
REVOKE USAGE ON TYPE
  public.location_area_type, public.reading_time_slot, public.reading_source
  FROM uhims_analyst, uhims_admin;

GRANT USAGE ON SCHEMA public, extensions TO uhims_analyst, uhims_admin;
GRANT SELECT ON public.locations, public.temperature_readings, public.analysis_reports
  TO uhims_analyst;
GRANT SELECT, INSERT, UPDATE ON public.locations TO uhims_admin;
GRANT INSERT ON public.temperature_readings, public.analysis_reports TO uhims_admin;
GRANT SELECT ON public.audit_log TO uhims_admin;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO uhims_admin;
GRANT USAGE ON TYPE public.location_area_type, public.reading_time_slot, public.reading_source
  TO uhims_analyst, uhims_admin;

DROP POLICY IF EXISTS uhims_analyst_locations_select ON public.locations;
DROP POLICY IF EXISTS uhims_admin_locations_insert ON public.locations;
DROP POLICY IF EXISTS uhims_admin_locations_update ON public.locations;
DROP POLICY IF EXISTS uhims_analyst_readings_select ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_admin_readings_insert ON public.temperature_readings;
DROP POLICY IF EXISTS uhims_analyst_reports_select ON public.analysis_reports;
DROP POLICY IF EXISTS uhims_admin_reports_insert ON public.analysis_reports;
DROP POLICY IF EXISTS uhims_admin_audit_select ON public.audit_log;
CREATE POLICY uhims_analyst_locations_select ON public.locations
  FOR SELECT TO uhims_analyst USING (true);
CREATE POLICY uhims_admin_locations_insert ON public.locations
  FOR INSERT TO uhims_admin WITH CHECK (true);
CREATE POLICY uhims_admin_locations_update ON public.locations
  FOR UPDATE TO uhims_admin USING (true) WITH CHECK (true);
CREATE POLICY uhims_analyst_readings_select ON public.temperature_readings
  FOR SELECT TO uhims_analyst USING (true);
CREATE POLICY uhims_admin_readings_insert ON public.temperature_readings
  FOR INSERT TO uhims_admin WITH CHECK (true);
CREATE POLICY uhims_analyst_reports_select ON public.analysis_reports
  FOR SELECT TO uhims_analyst USING (true);
CREATE POLICY uhims_admin_reports_insert ON public.analysis_reports
  FOR INSERT TO uhims_admin WITH CHECK (true);
CREATE POLICY uhims_admin_audit_select ON public.audit_log
  FOR SELECT TO uhims_admin USING (true);
