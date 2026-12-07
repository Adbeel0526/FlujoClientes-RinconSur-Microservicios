package cl.duocuc.rinconsur.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cl.duocuc.rinconsur.auth.data.entity.CredencialEntity;
import cl.duocuc.rinconsur.auth.data.entity.RecuperacionEntity;
import cl.duocuc.rinconsur.auth.data.repository.CredencialRepository;
import cl.duocuc.rinconsur.auth.data.repository.RecuperacionRepository;
import cl.duocuc.rinconsur.auth.dto.CambioContrasena;
import cl.duocuc.rinconsur.auth.dto.RestablecerContrasena;
import cl.duocuc.rinconsur.auth.exception.ErrorCuenta;

@Service
public class CambiosContrasena {

    private final AuthService autenticacion;
    private final CredencialRepository credenciales;
    private final RecuperacionRepository recuperaciones;
    private final PasswordEncoder codificadorContrasenas;
    private final SecureRandom aleatorio = new SecureRandom();
    private final HexFormat formato = HexFormat.of();
    private final SecretKeySpec claveRecuperacion;

    public CambiosContrasena(
            AuthService autenticacion,
            CredencialRepository credenciales,
            RecuperacionRepository recuperaciones,
            PasswordEncoder codificadorContrasenas,
            @Value("${seguridad.recuperacion.secreto}") String secreto) {
        this.autenticacion = autenticacion;
        this.credenciales = credenciales;
        this.recuperaciones = recuperaciones;
        this.codificadorContrasenas = codificadorContrasenas;
        byte[] clave = secreto.getBytes(StandardCharsets.UTF_8);
        if (clave.length < 32) {
            throw new IllegalArgumentException("El secreto de recuperación requiere al menos 32 bytes");
        }
        claveRecuperacion = new SecretKeySpec(clave, "HmacSHA256");
    }

    @Transactional
    public String emitir(long usuarioId) {
        if (credenciales.bloquear(usuarioId) == null) {
            return null;
        }

        Instant ahora = Instant.now();
        RecuperacionEntity anterior = recuperaciones.findById(usuarioId).orElse(null);
        if (anterior != null && anterior.getEmitida().plusSeconds(60).isAfter(ahora)) {
            return null;
        }

        for (int intento = 0; intento < 12; intento++) {
            String codigo = String.format(Locale.ROOT, "%06d", aleatorio.nextInt(1_000_000));
            String huella = huella(codigo);
            if (recuperaciones.usuarioPorHuella(huella) == null) {
                recuperaciones.saveAndFlush(new RecuperacionEntity(usuarioId, huella, ahora));
                return codigo;
            }
        }
        return null;
    }

    @Transactional
    public void cambiar(long usuarioId, CambioContrasena datos) {
        CredencialEntity credencial = credenciales.bloquear(usuarioId);
        if (credencial == null) {
            throw invalido();
        }

        if (datos.actual().getBytes(StandardCharsets.UTF_8).length > 72
                || !codificadorContrasenas.matches(datos.actual(), credencial.getContrasenaHash())) {
            throw new ErrorCuenta(HttpStatus.BAD_REQUEST, "La contraseña actual es incorrecta");
        }

        guardarNueva(credencial, datos.nueva());
        recuperaciones.deleteById(usuarioId);
    }

    @Transactional
    public void restablecer(RestablecerContrasena datos) {
        String huella = huella(datos.codigo());
        Long id = recuperaciones.usuarioPorHuella(huella);
        if (id == null) {
            throw invalido();
        }

        CredencialEntity credencial = credenciales.bloquear(id);
        if (credencial == null) {
            throw invalido();
        }

        RecuperacionEntity recuperacion = recuperaciones
                .buscarParaRestablecer(id)
                .orElseThrow(this::invalido);
        if (!recuperacion.getHuella().equals(huella)
                || !recuperacion.getEmitida().plusSeconds(900).isAfter(Instant.now())) {
            throw invalido();
        }

        try {
            autenticacion.obtenerUsuarioActual(id.toString());
        } catch (cl.duocuc.rinconsur.auth.exception.CredencialesInvalidasException error) {
            throw invalido();
        }
        guardarNueva(credencial, datos.nueva());
        recuperaciones.delete(recuperacion);
    }

    private void guardarNueva(CredencialEntity credencial, String nueva) {
        if (codificadorContrasenas.matches(nueva, credencial.getContrasenaHash())) {
            throw new ErrorCuenta(HttpStatus.BAD_REQUEST,
                    "La nueva contraseña no puede ser igual a la contraseña actual");
        }
        credencial.setContrasenaHash(Objects.requireNonNull(codificadorContrasenas.encode(nueva)));
    }

    private String huella(String codigo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(claveRecuperacion);
            return formato.formatHex(mac.doFinal(codigo.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("No se pudo calcular la huella de recuperación", error);
        }
    }

    private ErrorCuenta invalido() {
        return new ErrorCuenta(HttpStatus.BAD_REQUEST, "El código es inválido o ya caducó");
    }
}
