-- Aditiva e idempotente. Conserva los CV y las postulaciones existentes.
BEGIN;

CREATE TABLE IF NOT EXISTS archivos_curriculo (
    id_curriculo BIGINT PRIMARY KEY REFERENCES resumes(id_resume) ON DELETE CASCADE,
    id_postulante BIGINT NOT NULL,
    huella_original VARCHAR(64) NOT NULL CHECK (huella_original ~ '^[a-f0-9]{64}$'),
    pdf BYTEA NOT NULL CHECK (octet_length(pdf) BETWEEN 1 AND 2097152),
    paginas SMALLINT NOT NULL CHECK (paginas BETWEEN 1 AND 5),
    texto TEXT NOT NULL CHECK (length(texto) <= 40000),
    bytes_almacenados BIGINT NOT NULL CHECK (bytes_almacenados BETWEEN 1 AND 4194304),
    CONSTRAINT fk_archivos_curriculo_propietario FOREIGN KEY (id_postulante, id_curriculo)
        REFERENCES resumes(candidate_id_resume, id_resume) ON DELETE CASCADE,
    CONSTRAINT uq_archivos_curriculo_huella UNIQUE (id_postulante, huella_original)
);

CREATE TABLE IF NOT EXISTS paginas_curriculo (
    id_curriculo BIGINT NOT NULL REFERENCES archivos_curriculo(id_curriculo) ON DELETE CASCADE,
    numero SMALLINT NOT NULL CHECK (numero BETWEEN 1 AND 5),
    imagen BYTEA NOT NULL CHECK (octet_length(imagen) BETWEEN 1 AND 2097152),
    PRIMARY KEY (id_curriculo, numero)
);

CREATE INDEX IF NOT EXISTS idx_applications_resume ON applications(resume_id_application)
    WHERE resume_id_application IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_resumes_carga ON resumes(uploaded_at_resume);

-- El propietario de la BD puede administrar sus datos. Los clientes web no
-- reciben permisos; solo el rol JDBC de Spring obtiene una política explícita.
ALTER TABLE archivos_curriculo ENABLE ROW LEVEL SECURITY;
ALTER TABLE paginas_curriculo ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON archivos_curriculo, paginas_curriculo FROM PUBLIC;

COMMIT;
