\set ON_ERROR_STOP on
SET search_path TO primerpaso, pg_temp;
\ir ../migraciones/V006__identidades_google.sql

BEGIN;
REVOKE ALL ON primerpaso.identidades_google FROM PUBLIC, anon, authenticated, service_role, authenticator;
REVOKE ALL ON primerpaso.identidades_google FROM primerpaso_app;
GRANT SELECT, INSERT ON primerpaso.identidades_google TO primerpaso_app;

DROP POLICY IF EXISTS acceso_servidor ON primerpaso.identidades_google;
CREATE POLICY acceso_servidor ON primerpaso.identidades_google
    TO primerpaso_app USING (true) WITH CHECK (true);
COMMIT;
