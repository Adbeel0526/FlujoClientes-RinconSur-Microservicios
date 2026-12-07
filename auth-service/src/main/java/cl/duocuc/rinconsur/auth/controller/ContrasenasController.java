package cl.duocuc.rinconsur.auth.controller;

import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;
import cl.duocuc.rinconsur.auth.service.LimitesRecuperacion;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import cl.duocuc.rinconsur.auth.dto.CambioContrasena;
import cl.duocuc.rinconsur.auth.dto.RestablecerContrasena;
import cl.duocuc.rinconsur.auth.dto.SolicitudRecuperacion;
import cl.duocuc.rinconsur.auth.service.ContrasenasService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

@Tag(name = "Contraseñas", description = "Cambio y recuperación de contraseñas.")
@RestController
@RequestMapping("/api/v1/auth")
public class ContrasenasController {

    private static final Logger LOG = LoggerFactory.getLogger(ContrasenasController.class);
    private final ContrasenasService contrasenas;
    private final LimitesRecuperacion limites;
    private final TaskExecutor executor;

    public ContrasenasController(ContrasenasService contrasenas, LimitesRecuperacion limites,
            @Qualifier("recuperacionExecutor") TaskExecutor executor) {
        this.contrasenas = contrasenas;
        this.limites = limites;
        this.executor = executor;
    }

    @Operation(
            summary = "Solicitar código de recuperación",
            description = "Recibe un correo y solicita el envío de un código si la cuenta puede recuperarse.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Solicitud recibida sin confirmar entrega al buzón ni existencia de la cuenta.", content = @Content),
            @ApiResponse(responseCode = "400", description = "El correo o la solicitud son inválidos."),
            @ApiResponse(responseCode = "429", description = "Límite de solicitudes alcanzado."),
            @ApiResponse(responseCode = "503", description = "La cola de recuperación no está disponible.")
    })
    @PostMapping("/recuperacion")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void solicitar(@Valid @RequestBody SolicitudRecuperacion datos) {
        limites.registrar(LimitesRecuperacion.Operacion.SOLICITUD);
        try {
            executor.execute(() -> {
                try {
                    contrasenas.solicitar(datos.correo());
                } catch (RuntimeException error) {
                    LOG.warn("No se pudo procesar una solicitud de recuperación");
                }
            });
        } catch (TaskRejectedException error) {
            throw new ErrorCuenta(HttpStatus.SERVICE_UNAVAILABLE, "La recuperación está temporalmente ocupada");
        }
    }

    @Operation(
            summary = "Restablecer contraseña",
            description = "Establece una nueva contraseña mediante un código de seis dígitos, de un solo uso y vigente durante 15 minutos. Mínimo 8 caracteres, una mayúscula y dos números.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contraseña restablecida.", content = @Content),
            @ApiResponse(responseCode = "400", description = "Código inválido o vencido, o contraseña nueva inválida."),
            @ApiResponse(responseCode = "429", description = "Límite de intentos alcanzado."),
            @ApiResponse(responseCode = "503", description = "El servicio de usuarios no está disponible.")
    })
    @PutMapping("/recuperacion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restablecer(@Valid @RequestBody RestablecerContrasena datos) {
        limites.registrar(LimitesRecuperacion.Operacion.RESTABLECIMIENTO);
        this.contrasenas.restablecer(datos);
    }

    @Operation(
            summary = "Cambiar mi contraseña",
            description = "Verifica la contraseña actual y guarda una nueva para la cuenta autenticada. Mínimo 8 caracteres, una mayúscula y dos números.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contraseña actualizada.", content = @Content),
            @ApiResponse(responseCode = "400", description = "Contraseña actual incorrecta o contraseña nueva inválida."),
            @ApiResponse(responseCode = "401", description = "Sesión ausente o inválida."),
            @ApiResponse(responseCode = "503", description = "El servicio de usuarios no está disponible.")
    })
    @PutMapping("/contrasena")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cambiar(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CambioContrasena datos) {
        this.contrasenas.actualizar(jwt.getSubject(), datos);
    }
}
