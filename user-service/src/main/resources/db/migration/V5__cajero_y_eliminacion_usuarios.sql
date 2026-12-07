ALTER TABLE usuarios
    DROP CONSTRAINT ck_usuarios_rol,
    ADD CONSTRAINT ck_usuarios_rol_v5 CHECK (rol IN ('ADMINISTRADOR', 'SUPERVISOR', 'OBSERVADOR', 'CAJERO')),
    ADD COLUMN eliminado BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX usuarios_directorio ON usuarios(eliminado, rol, activo, id);
