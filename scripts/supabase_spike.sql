-- Run only on a disposable Supabase STAGING project as the postgres role.
-- psql-only script. It never contains or prints a cleartext password or verifier.
-- Supply UHIMS_SPIKE_SCRAM_VERIFIER in the process environment; generate it with
-- com.uhims.security.ScramVerifier; this script reads it from the environment.
\set ON_ERROR_STOP on
\getenv spike_scram_verifier UHIMS_SPIKE_SCRAM_VERIFIER

\if :{?spike_scram_verifier}
\else
  \echo 'ERROR: set UHIMS_SPIKE_SCRAM_VERIFIER to a SCRAM-SHA-256 verifier.'
  \quit 2
\endif

DO $block$
BEGIN
  IF current_user <> 'postgres' THEN
    RAISE EXCEPTION 'Run this staging spike as postgres; current_user is %', current_user;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'uhims_spike_group') THEN
    CREATE ROLE uhims_spike_group NOLOGIN;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'uhims_api') THEN
    CREATE SCHEMA uhims_api AUTHORIZATION postgres;
  END IF;
END
$block$;

REVOKE ALL ON SCHEMA uhims_api FROM PUBLIC;
DO $block$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN
    EXECUTE 'REVOKE ALL ON SCHEMA uhims_api FROM anon';
  END IF;
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN
    EXECUTE 'REVOKE ALL ON SCHEMA uhims_api FROM authenticated';
  END IF;
END
$block$;

CREATE OR REPLACE FUNCTION uhims_api.create_spike_login(p_verifier text)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions, pg_temp
AS $function$
BEGIN
  IF p_verifier !~ '^SCRAM-SHA-256\$[0-9]+:[A-Za-z0-9+/]+={0,2}\$[A-Za-z0-9+/]+={0,2}:[A-Za-z0-9+/]+={0,2}$' THEN
    RAISE EXCEPTION 'Expected a SCRAM-SHA-256 verifier';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'u_spike') THEN
    EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', 'u_spike', p_verifier);
  END IF;
END
$function$;
ALTER FUNCTION uhims_api.create_spike_login(text) OWNER TO postgres;

-- Capture the initial function ACL before hardening the staging test function.
SELECT r.rolname AS grantee,
       has_function_privilege(r.rolname, p.oid, 'EXECUTE') AS can_execute_before_revoke
FROM pg_roles r
CROSS JOIN pg_proc p
JOIN pg_namespace n ON n.oid = p.pronamespace
WHERE r.rolname IN ('anon', 'authenticated')
  AND n.nspname = 'uhims_api' AND p.proname = 'create_spike_login';

REVOKE ALL ON FUNCTION uhims_api.create_spike_login(text) FROM PUBLIC;
DO $block$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN
    EXECUTE 'REVOKE ALL ON FUNCTION uhims_api.create_spike_login(text) FROM anon';
  END IF;
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN
    EXECUTE 'REVOKE ALL ON FUNCTION uhims_api.create_spike_login(text) FROM authenticated';
  END IF;
END
$block$;
GRANT EXECUTE ON FUNCTION uhims_api.create_spike_login(text) TO postgres;

SELECT uhims_api.create_spike_login(:'spike_scram_verifier');
GRANT uhims_spike_group TO u_spike;
ALTER ROLE u_spike CONNECTION LIMIT 1;

-- Evidence for assumption (c): owner and privilege of the SECURITY DEFINER function.
SELECT p.oid::regprocedure AS function_name,
       pg_get_userbyid(p.proowner) AS function_owner,
       p.prosecdef AS security_definer,
       has_function_privilege('postgres', p.oid, 'EXECUTE') AS postgres_can_execute,
       EXISTS (
         SELECT 1 FROM aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a
         WHERE a.grantee = 0 AND a.privilege_type = 'EXECUTE'
       ) AS public_can_execute
FROM pg_proc p
JOIN pg_namespace n ON n.oid = p.pronamespace
WHERE n.nspname = 'uhims_api' AND p.proname = 'create_spike_login';

-- Evidence for assumption (d): explicit SELECT and EXECUTE privileges, by object.
SELECT r.rolname AS grantee,
       format('%I.%I', n.nspname, c.relname) AS public_table,
       has_table_privilege(r.rolname, c.oid, 'SELECT') AS can_select
FROM pg_roles r
CROSS JOIN pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE r.rolname IN ('anon', 'authenticated')
  AND n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm', 'f')
ORDER BY r.rolname, c.relname;

SELECT r.rolname AS grantee,
       has_function_privilege(r.rolname, p.oid, 'EXECUTE') AS can_execute_test_function
FROM pg_roles r
CROSS JOIN pg_proc p
JOIN pg_namespace n ON n.oid = p.pronamespace
WHERE r.rolname IN ('anon', 'authenticated')
  AND n.nspname = 'uhims_api' AND p.proname = 'create_spike_login';

-- Show customized defaults for the owner, including PUBLIC and service_role.
-- No rows means no owner-specific defaults were found for that object class.
SELECT d.object_type,
       'postgres' AS owner_role,
       CASE WHEN acl.grantee = 0 THEN 'PUBLIC' ELSE grantee.rolname END AS grantee,
       acl.privilege_type,
       acl.is_grantable
FROM (VALUES ('r'::"char"), ('S'::"char"), ('f'::"char")) AS d(object_type)
CROSS JOIN LATERAL aclexplode(
  acldefault(d.object_type, (SELECT oid FROM pg_roles WHERE rolname = 'postgres'))
) acl
LEFT JOIN pg_roles grantee ON grantee.oid = acl.grantee
ORDER BY object_type, grantee, privilege_type;

SELECT d.defaclobjtype AS object_type,
       pg_get_userbyid(d.defaclrole) AS owner_role,
       coalesce(n.nspname, '<all schemas>') AS schema_name,
       CASE WHEN acl.grantee = 0 THEN 'PUBLIC' ELSE grantee.rolname END AS grantee,
       acl.privilege_type,
       acl.is_grantable
FROM pg_default_acl d
LEFT JOIN pg_namespace n ON n.oid = d.defaclnamespace
CROSS JOIN LATERAL aclexplode(d.defaclacl) acl
LEFT JOIN pg_roles grantee ON grantee.oid = acl.grantee
WHERE d.defaclrole = (SELECT oid FROM pg_roles WHERE rolname = 'postgres')
  AND (n.nspname = 'public' OR d.defaclnamespace = 0)
  AND (acl.grantee = 0 OR grantee.rolname IN ('anon', 'authenticated', 'service_role'))
ORDER BY object_type, schema_name, grantee, privilege_type;

SELECT rolname, rolcanlogin, rolconnlimit,
       pg_has_role('u_spike', 'uhims_spike_group', 'MEMBER') AS spike_is_group_member
FROM pg_roles WHERE rolname IN ('u_spike', 'uhims_spike_group');
