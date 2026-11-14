\set ON_ERROR_STOP on
SET search_path TO primerpaso, pg_temp;
\ir ../migraciones/V005__curriculos_pdf.sql

BEGIN;
REVOKE ALL ON primerpaso.archivos_curriculo, primerpaso.paginas_curriculo
    FROM PUBLIC, anon, authenticated, service_role, authenticator;
GRANT SELECT, INSERT ON primerpaso.resumes, primerpaso.archivos_curriculo,
    primerpaso.paginas_curriculo TO primerpaso_app;
GRANT DELETE ON primerpaso.resumes TO primerpaso_app;
REVOKE UPDATE ON primerpaso.resumes FROM primerpaso_app;
REVOKE UPDATE, DELETE ON primerpaso.archivos_curriculo, primerpaso.paginas_curriculo FROM primerpaso_app;
GRANT USAGE ON SEQUENCE primerpaso.resumes_id_resume_seq TO primerpaso_app;
GRANT UPDATE (resume_id_application) ON primerpaso.applications TO primerpaso_app;

DROP POLICY IF EXISTS acceso_servidor ON primerpaso.resumes;
CREATE POLICY acceso_servidor ON primerpaso.resumes TO primerpaso_app USING (true) WITH CHECK (true);
DROP POLICY IF EXISTS acceso_servidor ON primerpaso.archivos_curriculo;
CREATE POLICY acceso_servidor ON primerpaso.archivos_curriculo TO primerpaso_app USING (true) WITH CHECK (true);
DROP POLICY IF EXISTS acceso_servidor ON primerpaso.paginas_curriculo;
CREATE POLICY acceso_servidor ON primerpaso.paginas_curriculo TO primerpaso_app USING (true) WITH CHECK (true);
COMMIT;
