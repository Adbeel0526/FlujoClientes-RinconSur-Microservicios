ALTER TABLE registros ADD COLUMN rango_edad VARCHAR(20)
    CHECK (rango_edad IN ('EDAD_0_17', 'EDAD_18_29', 'EDAD_30_44', 'EDAD_45_59', 'EDAD_60_80', 'EDAD_81_MAS'));

CREATE TABLE compradores (
    id CHAR(36) PRIMARY KEY,
    sesion_id CHAR(36) NOT NULL,
    rango_edad VARCHAR(20) NOT NULL CHECK (rango_edad IN ('EDAD_0_17', 'EDAD_18_29', 'EDAD_30_44', 'EDAD_45_59', 'EDAD_60_80', 'EDAD_81_MAS')),
    registrada DATETIME(6) NOT NULL,
    FOREIGN KEY (sesion_id) REFERENCES sesiones(id)
);

CREATE INDEX compradores_sesion_rango ON compradores(sesion_id, rango_edad);
