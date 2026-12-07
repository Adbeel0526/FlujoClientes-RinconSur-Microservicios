package cl.duocuc.rinconsur.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UsuarioDatos(
        @NotBlank(message = "Debes ingresar un nombre")
        @NombrePersona
        @Size(max = 100)
        String nombre,
        @NotBlank
        @Email
        @Size(max = 254)
        String correo,
        @NotNull RolCuenta rol,
        @NotBlank(message = "Debes ingresar un apellido") @NombrePersona @Size(max = 100) String apellido,
        @TelefonoChileno String telefono) {
    public UsuarioDatos {
        nombre = nombre == null ? null : nombre.strip();
        apellido = apellido == null ? null : apellido.strip();
        correo = correo == null ? null : correo.strip();
        telefono = TelefonoChileno.Formato.nacional(telefono);
    }
}
