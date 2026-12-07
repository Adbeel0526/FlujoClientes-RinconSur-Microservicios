package cl.duocuc.rinconsur.operations;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CompradorRequest(@NotNull UUID id, @NotNull RangoEdad rangoEdad) {}
