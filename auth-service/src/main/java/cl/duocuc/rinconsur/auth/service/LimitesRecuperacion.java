package cl.duocuc.rinconsur.auth.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;

@Service
public class LimitesRecuperacion {
    public enum Operacion {
        SOLICITUD(30, 60),
        RESTABLECIMIENTO(20, 300);

        private final int maximo;
        private final int segundos;

        Operacion(int maximo, int segundos) {
            this.maximo = maximo;
            this.segundos = segundos;
        }
    }

    private record Ventana(LocalDateTime inicio, int cantidad) {}

    private final JdbcClient jdbc;

    public LimitesRecuperacion(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrar(Operacion operacion) {
        var ventana = jdbc.sql("SELECT inicio, cantidad FROM limites_recuperacion WHERE tipo = ? FOR UPDATE")
                .param(operacion.name())
                .query((fila, numero) -> new Ventana(fila.getObject("inicio", LocalDateTime.class),
                        fila.getInt("cantidad")))
                .single();
        LocalDateTime ahora = LocalDateTime.now(ZoneOffset.UTC);
        boolean renovar = !ventana.inicio().plusSeconds(operacion.segundos).isAfter(ahora);
        if (!renovar && ventana.cantidad() >= operacion.maximo) {
            throw new ErrorCuenta(HttpStatus.TOO_MANY_REQUESTS, "Demasiados intentos. Intenta más tarde");
        }
        jdbc.sql("UPDATE limites_recuperacion SET inicio = ?, cantidad = ? WHERE tipo = ?")
                .params(renovar ? ahora : ventana.inicio(), renovar ? 1 : ventana.cantidad() + 1, operacion.name())
                .update();
    }
}
