package cl.duocuc.rinconsur.auth.client;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;

import cl.duocuc.rinconsur.auth.dto.CorreoRecuperacionRequest;

import org.springframework.http.HttpStatus;
import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;
import java.util.Map;
import reactor.core.publisher.Mono;

@Component
public class CorreoClient {

    private final WebClient cliente;

    public CorreoClient(
            @LoadBalanced WebClient.Builder constructorCliente,
            @Value("${seguridad.interna.token}") String token) {
        cliente = constructorCliente
                .clone()
                .baseUrl("http://notification-service")
                .defaultHeader("X-Service-Token", token)
                .build();
    }

    public void enviar(String correo, String codigo) {
        enviar("/internal/notifications/password-reset", new CorreoRecuperacionRequest(correo, codigo));
    }

    public void enviarTemporal(String correo, String clave) {
        enviar("/internal/notifications/temporary-password", Map.of("correo", correo, "contrasena", clave));
    }

    private void enviar(String ruta, Object solicitud) {
        try {
            cliente
                    .post()
                    .uri(ruta)
                    .bodyValue(solicitud)
                    .retrieve()
                    .toBodilessEntity()
                    .timeout(Duration.ofSeconds(16), Mono.error(new ErrorCuenta(HttpStatus.SERVICE_UNAVAILABLE,
                            "No se pudo confirmar el envío del correo")))
                    .filter(respuesta -> respuesta.getStatusCode() == HttpStatus.NO_CONTENT)
                    .switchIfEmpty(Mono.error(new ErrorCuenta(HttpStatus.SERVICE_UNAVAILABLE,
                            "No se pudo confirmar el envío del correo")))
                    .block();
        } catch (WebClientException | IllegalStateException error) {
            throw new ErrorCuenta(HttpStatus.SERVICE_UNAVAILABLE, "No se pudo confirmar el envío del correo");
        }
    }
}
