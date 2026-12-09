-- Version 11.1 places provisioning before the fixed V12 audit migration.
-- Functions are owner-only SECURITY DEFINER entry points; Java passes a SCRAM
-- verifier and never interpolates a role name or password into SQL text.
CREATE OR REPLACE FUNCTION uhims_api.create_user(
  p_username TEXT,
  p_role TEXT,
  p_scram_verifier TEXT
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions, pg_temp
AS $function$
DECLARE
  role_name TEXT;
  group_name TEXT;
BEGIN
  IF p_username IS NULL OR p_username !~ '^[a-z][a-z0-9_]{2,31}$' THEN
    RAISE EXCEPTION 'Invalid username' USING ERRCODE = '22023';
  END IF;
  IF p_role IS NULL OR p_role NOT IN ('analyst', 'admin') THEN
    RAISE EXCEPTION 'Role must be analyst or admin' USING ERRCODE = '22023';
  END IF;
  IF p_scram_verifier IS NULL OR p_scram_verifier !~
    '^SCRAM-SHA-256\$[0-9]+:[A-Za-z0-9+/]+={0,2}\$[A-Za-z0-9+/]+={0,2}:[A-Za-z0-9+/]+={0,2}$' THEN
    RAISE EXCEPTION 'Expected a SCRAM-SHA-256 verifier' USING ERRCODE = '22023';
  END IF;

  role_name := format('u_%s', p_username);
  group_name := CASE p_role
    WHEN 'admin' THEN 'uhims_admin'
    ELSE 'uhims_analyst'
  END;
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
    RAISE EXCEPTION 'Database login already exists' USING ERRCODE = '42710';
  END IF;

  EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', role_name, p_scram_verifier);
  EXECUTE format('GRANT %I TO %I', group_name, role_name);
END
$function$;

CREATE OR REPLACE FUNCTION uhims_api.disable_user(p_username TEXT)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions, pg_temp
AS $function$
DECLARE role_name TEXT;
BEGIN
  IF p_username IS NULL OR p_username !~ '^[a-z][a-z0-9_]{2,31}$' THEN
    RAISE EXCEPTION 'Invalid username' USING ERRCODE = '22023';
  END IF;
  role_name := format('u_%s', p_username);
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
    RAISE EXCEPTION 'Database login does not exist' USING ERRCODE = '42704';
  END IF;
  EXECUTE format('ALTER ROLE %I NOLOGIN', role_name);
END
$function$;

CREATE OR REPLACE FUNCTION uhims_api.reset_password(
  p_username TEXT,
  p_scram_verifier TEXT
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions, pg_temp
AS $function$
DECLARE role_name TEXT;
BEGIN
  IF p_username IS NULL OR p_username !~ '^[a-z][a-z0-9_]{2,31}$' THEN
    RAISE EXCEPTION 'Invalid username' USING ERRCODE = '22023';
  END IF;
  IF p_scram_verifier IS NULL OR p_scram_verifier !~
    '^SCRAM-SHA-256\$[0-9]+:[A-Za-z0-9+/]+={0,2}\$[A-Za-z0-9+/]+={0,2}:[A-Za-z0-9+/]+={0,2}$' THEN
    RAISE EXCEPTION 'Expected a SCRAM-SHA-256 verifier' USING ERRCODE = '22023';
  END IF;
  role_name := format('u_%s', p_username);
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
    RAISE EXCEPTION 'Database login does not exist' USING ERRCODE = '42704';
  END IF;
  EXECUTE format('ALTER ROLE %I PASSWORD %L', role_name, p_scram_verifier);
END
$function$;

REVOKE ALL ON FUNCTION uhims_api.create_user(TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION uhims_api.disable_user(TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION uhims_api.reset_password(TEXT, TEXT) FROM PUBLIC;
DO $block$
DECLARE grantee_name TEXT;
BEGIN
  FOREACH grantee_name IN ARRAY ARRAY['anon', 'authenticated', 'service_role', 'uhims_analyst', 'uhims_admin'] LOOP
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = grantee_name) THEN
      EXECUTE format(
        'REVOKE ALL ON FUNCTION uhims_api.create_user(TEXT, TEXT, TEXT) FROM %I', grantee_name
      );
      EXECUTE format(
        'REVOKE ALL ON FUNCTION uhims_api.disable_user(TEXT) FROM %I', grantee_name
      );
      EXECUTE format(
        'REVOKE ALL ON FUNCTION uhims_api.reset_password(TEXT, TEXT) FROM %I', grantee_name
      );
    END IF;
  END LOOP;
END
$block$;
DO $block$
BEGIN
  EXECUTE format(
    'GRANT EXECUTE ON FUNCTION uhims_api.create_user(TEXT, TEXT, TEXT) TO %I', current_user
  );
  EXECUTE format(
    'GRANT EXECUTE ON FUNCTION uhims_api.disable_user(TEXT) TO %I', current_user
  );
  EXECUTE format(
    'GRANT EXECUTE ON FUNCTION uhims_api.reset_password(TEXT, TEXT) TO %I', current_user
  );
END
$block$;
