package cl.duocuc.rinconsur.operations;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record RegistroRequest(
    @NotNull UUID id,
    @NotNull Categoria categoria,
    @io.swagger.v3.oas.annotations.media.Schema(description = "Obligatorio para visitas nuevas. Opcional en tránsito y no determinados.")
    RangoEdad rangoEdad
) {}
