CREATE TABLE limites_recuperacion (
    tipo VARCHAR(20) PRIMARY KEY,
    inicio DATETIME(6) NOT NULL,
    cantidad INTEGER NOT NULL
);

INSERT INTO limites_recuperacion (tipo, inicio, cantidad) VALUES
    ('SOLICITUD', '2000-01-01 00:00:00', 0),
    ('RESTABLECIMIENTO', '2000-01-01 00:00:00', 0);
