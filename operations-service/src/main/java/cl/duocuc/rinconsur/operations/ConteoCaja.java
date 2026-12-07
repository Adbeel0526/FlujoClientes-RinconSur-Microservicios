package cl.duocuc.rinconsur.operations;

import java.time.LocalDate;
import java.util.List;

public record ConteoCaja(
        LocalDate fecha,
        String zona,
        long cajeroId,
        long totalCompradores,
        List<Rango> porRangoEdad
) {
    public record Rango(RangoEdad rangoEdad, long compradores) {}
}
