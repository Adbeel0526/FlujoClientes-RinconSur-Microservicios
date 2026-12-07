package cl.duocuc.rinconsur.operations;

import java.time.LocalDate;
import java.util.List;

public record EstadisticaDiaria(
        LocalDate fecha,
        String zona,
        long totalPersonasRegistradas,
        long totalVisitas,
        long totalTransito,
        long totalNoDeterminados,
        long totalCompradores,
        long totalNoCompradoresEstimados,
        long visitasSinRangoEdad,
        boolean inconsistenciaConteo,
        List<Rango> porRangoEdad
) {
    public record Rango(
            RangoEdad rangoEdad,
            long visitas,
            long compradores,
            long noCompradoresEstimados,
            boolean inconsistenciaConteo
    ) {}
}
