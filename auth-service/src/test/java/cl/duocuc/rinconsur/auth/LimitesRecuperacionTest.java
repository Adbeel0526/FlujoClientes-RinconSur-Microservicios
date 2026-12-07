package cl.duocuc.rinconsur.auth;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;
import cl.duocuc.rinconsur.auth.service.LimitesRecuperacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LimitesRecuperacionTest {

    @Test
    void limitaIntentosCompartidosYRenuevaLaVentana() {
        var origen = new SingleConnectionDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "", true);
        try {
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V3__limites_recuperacion.sql"))
                    .execute(origen);
            var jdbc = JdbcClient.create(origen);
            var primerProceso = new LimitesRecuperacion(jdbc);
            var segundoProceso = new LimitesRecuperacion(jdbc);

            for (int intento = 0; intento < 20; intento++) {
                primerProceso.registrar(LimitesRecuperacion.Operacion.RESTABLECIMIENTO);
            }
            assertEquals(HttpStatus.TOO_MANY_REQUESTS, assertThrows(ErrorCuenta.class,
                    () -> segundoProceso.registrar(LimitesRecuperacion.Operacion.RESTABLECIMIENTO)).getEstado());
            segundoProceso.registrar(LimitesRecuperacion.Operacion.SOLICITUD);
            jdbc.sql("UPDATE limites_recuperacion SET inicio = TIMESTAMP '2000-01-01 00:00:00' WHERE tipo = 'RESTABLECIMIENTO'")
                    .update();
            segundoProceso.registrar(LimitesRecuperacion.Operacion.RESTABLECIMIENTO);
            assertEquals(1, jdbc.sql("SELECT cantidad FROM limites_recuperacion WHERE tipo = 'RESTABLECIMIENTO'")
                    .query(Integer.class).single());
        } finally {
            origen.destroy();
        }
    }
}
