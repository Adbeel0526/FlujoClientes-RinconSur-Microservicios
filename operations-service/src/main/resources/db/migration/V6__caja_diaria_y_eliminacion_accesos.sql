ALTER TABLE accesos ADD COLUMN eliminado BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE registros ADD COLUMN registrada DATETIME(6);
CREATE INDEX registros_fecha_categoria ON registros(registrada, categoria);

ALTER TABLE compradores MODIFY COLUMN sesion_id CHAR(36) NULL;
ALTER TABLE compradores ADD COLUMN cajero_id BIGINT;
ALTER TABLE compradores ADD CONSTRAINT ck_compradores_origen CHECK (
    (sesion_id IS NOT NULL AND cajero_id IS NULL)
    OR (sesion_id IS NULL AND cajero_id IS NOT NULL AND cajero_id > 0)
);

CREATE INDEX compradores_fecha ON compradores(registrada);
CREATE INDEX compradores_cajero_fecha ON compradores(cajero_id, registrada);
CREATE INDEX sesiones_inicio ON sesiones(inicio);
