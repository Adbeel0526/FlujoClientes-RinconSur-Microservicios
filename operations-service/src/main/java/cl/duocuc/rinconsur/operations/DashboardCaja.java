package cl.duocuc.rinconsur.operations;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

public record DashboardCaja(
        LocalDate fecha,
        String zona,
        @Schema(description = "Sesiones finalizadas con inicio programado dentro de la jornada.")
        long sesionesRealizadas,
        @Schema(description = "Sesiones en curso con inicio programado dentro de la jornada.")
        long sesionesEnCurso,
        long totalPersonasRegistradas,
        long totalVisitas,
        long totalTransito,
        long totalNoDeterminados,
        long totalCompradores,
        long totalNoCompradoresEstimados,
        long totalCompradoresPropios
) {}
