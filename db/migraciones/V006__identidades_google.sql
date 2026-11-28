-- Vincula una identidad de Google a una cuenta existente de PrimerPaso.
BEGIN;

CREATE TABLE IF NOT EXISTS identidades_google (
    id_usuario BIGINT PRIMARY KEY REFERENCES users(id_user) ON DELETE CASCADE,
    identificador_google VARCHAR(255) NOT NULL UNIQUE CHECK (identificador_google ~ '^[!-~]{1,255}$')
);

ALTER TABLE identidades_google ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON identidades_google FROM PUBLIC;

COMMIT;
