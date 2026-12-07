package cl.duocuc.rinconsur.user.dto;

import cl.duocuc.rinconsur.user.model.Rol;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UsuarioRequest(
        @NotBlank(message = "Debes ingresar un nombre") @NombrePersona @Size(max = 100, message = "El nombre no puede superar los 100 caracteres") String nombre,
        @NotBlank(message = "Debes ingresar un correo") @Email(message = "Debes ingresar un correo válido") @Size(max = 254, message = "El correo no puede superar los 254 caracteres") String correo,
        @NotNull Rol rol,
        Boolean activo,
        @NotBlank(message = "Debes ingresar un apellido") @NombrePersona @Size(max = 100) String apellido,
        Boolean altaPendiente,
        @TelefonoChileno String telefono) {
    public UsuarioRequest {
        nombre = nombre == null ? null : nombre.strip();
        apellido = apellido == null ? null : apellido.strip();
        altaPendiente = Boolean.TRUE.equals(altaPendiente);
        correo = correo == null ? null : correo.strip();
        telefono = TelefonoChileno.Formato.nacional(telefono);
    }

}
