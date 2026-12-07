package cl.duocuc.rinconsur.auth.client;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import cl.duocuc.rinconsur.auth.dto.ActividadCuenta;
import cl.duocuc.rinconsur.auth.dto.PaginaCuentas;
import cl.duocuc.rinconsur.auth.dto.PerfilCuenta;
import cl.duocuc.rinconsur.auth.dto.PerfilDatos;
import cl.duocuc.rinconsur.auth.dto.UsuarioInterno;
import cl.duocuc.rinconsur.auth.dto.UsuarioResponse;
import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;
import cl.duocuc.rinconsur.auth.exception.UsuarioNoEncontradoException;
import cl.duocuc.rinconsur.auth.exception.UsuariosNoDisponibleException;

import reactor.core.publisher.Mono;

@Component
public class UsuarioClient {

    private final WebClient usuarios;

    public UsuarioClient(
            @LoadBalanced WebClient.Builder constructorCliente,
            @Value("${seguridad.interna.token}") String token) {
        usuarios = constructorCliente
                .clone()
                .baseUrl("http://user-service")
                .defaultHeader("X-Service-Token", token)
                .codecs(c -> c.defaultCodecs().maxInMemorySize(512 * 1024))
                .build();
    }

    public UsuarioResponse obtenerPorCorreo(String correo) {
        return consultar(usuarios
                .get()
                .uri(constructorCliente -> constructorCliente
                        .path("/internal/users/por-correo")
                        .queryParam("correo", "{correo}")
                        .build(correo.strip().toLowerCase(Locale.ROOT))),
                UsuarioResponse.class);
    }

    public UsuarioResponse obtenerPorId(long id) {
        return consultar(usuarios.get().uri("/internal/users/{id}", id), UsuarioResponse.class);
    }

    public PaginaCuentas listar(int pagina, String buscar, cl.duocuc.rinconsur.auth.dto.RolCuenta rol, Boolean activo) {
        return consultar(usuarios.get().uri(uri -> {
            var consulta = uri.path("/internal/users").queryParam("pagina", pagina).queryParam("cantidad", 20);
            var parametros = new java.util.HashMap<String, Object>();
            if (buscar != null && !buscar.isBlank()) {
                consulta.queryParam("buscar", "{buscar}");
                parametros.put("buscar", buscar.strip());
            }
            if (rol != null) {
                consulta.queryParam("rol", rol.name());
            }
            if (activo != null) {
                consulta.queryParam("activo", activo);
            }
            return consulta.build(parametros);
        }), PaginaCuentas.class);
    }

    public void eliminar(long id, long actor) {
        consultar(usuarios.delete().uri("/internal/users/{id}", id)
                .header("X-Actor-Id", Long.toString(actor)).retrieve().toBodilessEntity());
    }

    public UsuarioResponse crear(UsuarioInterno datos, long actor) {
        return consultar(usuarios
                .post()
                .uri("/internal/users")
                .header("X-Actor-Id", Long.toString(actor))
                .bodyValue(datos), UsuarioResponse.class);
    }

    public UsuarioResponse editar(long id, UsuarioInterno datos, long actor) {
        return consultar(usuarios
                .put()
                .uri("/internal/users/{id}", id)
                .header("X-Actor-Id", Long.toString(actor))
                .bodyValue(datos), UsuarioResponse.class);
    }

    public UsuarioResponse estado(long id, boolean activo, long actor) {
        return cambiarEstado(id, activo, actor, false);
    }

    public UsuarioResponse confirmarAlta(long id, long actor) {
        return cambiarEstado(id, true, actor, true);
    }

    private UsuarioResponse cambiarEstado(long id, boolean activo, long actor, boolean confirmarAlta) {
        return consultar(usuarios
                .patch()
                .uri("/internal/users/{id}/estado", id)
                .header("X-Actor-Id", Long.toString(actor))
                .bodyValue(java.util.Map.of("activo", activo, "confirmarAlta", confirmarAlta)), UsuarioResponse.class);
    }

    public List<ActividadCuenta> actividad() {
        return consultar(usuarios
                .get()
                .uri("/internal/users/auditoria")
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<List<ActividadCuenta>>() {
                }));
    }

    public PerfilCuenta perfil(long id) {
        return consultar(usuarios.get().uri("/internal/users/{id}/perfil", id), PerfilCuenta.class);
    }

    public PerfilCuenta editarPerfil(long id, PerfilDatos datos) {
        return consultar(usuarios.put().uri("/internal/users/{id}/perfil", id).bodyValue(datos),
                PerfilCuenta.class);
    }

    private <T> T consultar(WebClient.RequestHeadersSpec<?> solicitud, Class<T> tipo) {
        return consultar(solicitud.retrieve().bodyToMono(tipo));
    }

    private <T> T consultar(Mono<T> respuesta) {
        try {
            return respuesta
                    .timeout(Duration.ofSeconds(5), Mono.error(new UsuariosNoDisponibleException()))
                    .blockOptional()
                    .orElseThrow(UsuariosNoDisponibleException::new);
        } catch (WebClientResponseException error) {
            throw switch (error.getStatusCode().value()) {
                case 400 -> {
                    var detalle = error.getResponseBodyAs(cl.duocuc.rinconsur.auth.exception.ErrorResponse.class);
                    yield new ErrorCuenta(HttpStatus.BAD_REQUEST,
                            detalle == null ? "Revisa los datos ingresados" : detalle.mensaje());
                }
                case 404 -> new UsuarioNoEncontradoException();
                case 403, 409 -> {
                    HttpStatus estado = HttpStatus.valueOf(error.getStatusCode().value());
                    var detalle = error.getResponseBodyAs(cl.duocuc.rinconsur.auth.exception.ErrorResponse.class);
                    yield new ErrorCuenta(estado, detalle == null ? "La operación entra en conflicto o no está permitida"
                            : detalle.mensaje());
                }
                default -> new UsuariosNoDisponibleException();
            };
        } catch (WebClientException error) {
            throw new UsuariosNoDisponibleException();
        }
    }
}
