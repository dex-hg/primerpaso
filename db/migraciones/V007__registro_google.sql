-- Las cuentas creadas con Google se vinculan en la misma transacción del registro.
BEGIN;
ALTER TABLE users ALTER COLUMN password_hash_user DROP NOT NULL;
COMMIT;
