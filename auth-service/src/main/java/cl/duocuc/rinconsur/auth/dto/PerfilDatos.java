package cl.duocuc.rinconsur.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PerfilDatos(
        @NotBlank(message = "Debes ingresar un nombre")
        @NombrePersona
        @Size(max = 100)
        String nombre,
        @NotBlank(message = "Debes ingresar un apellido") @NombrePersona @Size(max = 100) String apellido,
        @NotBlank
        @Email
        @Size(max = 254)
        String correo,
        @TelefonoChileno
        String telefono,
        @Size(max = 350000) String foto) {

    public PerfilDatos {
        nombre = nombre == null ? null : nombre.strip();
        apellido = apellido == null ? null : apellido.strip();
        telefono = TelefonoChileno.Formato.nacional(telefono);
        correo = correo == null ? null : correo.strip();
    }
}
