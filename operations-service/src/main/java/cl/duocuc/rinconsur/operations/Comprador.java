package cl.duocuc.rinconsur.operations;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Comprador(UUID id, long cajeroId, RangoEdad rangoEdad, OffsetDateTime registrada) {}
