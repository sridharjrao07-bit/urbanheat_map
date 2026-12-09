# Supabase staging spike

This is a destructive-capability check, not an application migration. Run it
only against a disposable **STAGING** project that contains no production data.
It creates `uhims_spike_group`, `uhims_api`, `u_spike`, and one test function;
it changes the test login's connection limit. Do not run against production.

## Before running

1. Confirm the staging project supports a PostgreSQL Session Pooler connection
   on port `5432`. Do not use the Transaction Pooler on port `6543`.
2. Obtain the project reference and Session Pooler host from the Supabase
   dashboard. Confirm the staging `postgres` role is not assumed to be a
   superuser; this spike tests whether it has `CREATEROLE`.
3. Use a recent JDK and compile the repository's `ScramVerifier` class. Generate
   a unique printable-ASCII password of at least 12 characters. Build the
   project, then run `java -cp target/classes com.uhims.security.ScramVerifier`
   from an interactive terminal. It reads the password without echo and prints
   only the SCRAM verifier. Capture that output in the environment variable
   `UHIMS_SPIKE_SCRAM_VERIFIER` for `psql`. Keep both values out of shell
   history, screenshots, SQL editor history, logs, and Git. Never paste a
   cleartext password into SQL.
4. Use the project owner connection (role `postgres`) to run
   `scripts/supabase_spike.sql` with `psql -v ON_ERROR_STOP=1 -f ...`.
   The script checks that `current_user` is `postgres`, creates the group,
   installs the restricted `SECURITY DEFINER` test function, then creates the
   login using the SCRAM verifier. It prints privilege checks for all tables
   in `public` and for the test function, if `anon` and `authenticated` exist.
   Save the output with the verifier and all connection details redacted.

## Verify session identity and connection limit

Connect with the staging Session Pooler. The pooler username format is
`u_spike.<project-ref>`; substitute the actual project reference. Enter the
test password at the prompt, rather than putting it in the command line:

```sh
psql "host=<session-pooler-host> port=5432 dbname=postgres user=u_spike.<project-ref> sslmode=require" -W -c "SELECT session_user, current_user, pg_has_role(session_user, 'uhims_spike_group', 'MEMBER') AS is_group_member;"
```

The returned `session_user` must be `u_spike`, and `is_group_member` must be
true. To check `CONNECTION LIMIT 1`, keep one `u_spike` connection open and
attempt a second concurrent connection. The second must be rejected for the
connection limit. Close the first connection afterward. Do not raise the limit
to make the check pass.

## Results to paste into `FIXLOG.md`

Record only redacted evidence: staging project reference (not host or secret),
the Session Pooler `session_user`, group membership, function owner and
`SECURITY DEFINER` result, table/function privilege rows for `anon` and
`authenticated`, and whether the second concurrent login was rejected.
Mark each assumption in FIXLOG as **CONFIRMED** or **CORRECTED**:

- `postgres` is not superuser and has `CREATEROLE` (the function creation
  succeeds while `current_user = postgres`).
- Pooler usernames use `<role>.<project-ref>`.
- The Data API exposes `public`; report actual default privileges for
  `anon`, `authenticated`, and `service_role` on new objects.
- New functions are executable by `PUBLIC` by default unless revoked.
- No `pg_hba` or server-GUC control is available to the project owner.

If an assumption is false or the spike cannot complete, paste the redacted
error and mark it **CORRECTED** or **BLOCKED**. Do not paste passwords,
verifiers, API keys, database URLs, or other secrets. S2 and S3 remain blocked
until these results are recorded and all assumptions are resolved.
