package cl.duocuc.rinconsur.operations;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

public record Conteo(
        long transito,
        long visita,
        long noDeterminado,
        List<ConteoEdad> porRangoEdad
) {
    private static final List<ConteoEdad> SIN_REGISTROS = Arrays.stream(RangoEdad.values())
            .map(rango -> new ConteoEdad(rango, 0, 0))
            .toList();

    public Conteo(long transito, long visita, long noDeterminado) {
        this(transito, visita, noDeterminado, SIN_REGISTROS);
    }

    public Conteo() {
        this(0, 0, 0);
    }

    public long getTotal() {
        return transito + visita + noDeterminado;
    }

    public long getTotalVisitas() {
        return visita;
    }

    public long getTotalCompradores() {
        return porRangoEdad.stream().mapToLong(ConteoEdad::compradores).sum();
    }

    public long getVisitasSinRangoEdad() {
        return visita - porRangoEdad.stream().mapToLong(ConteoEdad::visitas).sum();
    }

    public Conteo plus(Conteo otro) {
        List<ConteoEdad> edades = IntStream.range(0, porRangoEdad.size())
                .mapToObj(indice -> {
                    ConteoEdad primero = porRangoEdad.get(indice);
                    ConteoEdad segundo = otro.porRangoEdad.get(indice);
                    return new ConteoEdad(primero.rangoEdad(), primero.visitas() + segundo.visitas(),
                            primero.compradores() + segundo.compradores());
                })
                .toList();
        return new Conteo(transito + otro.transito, visita + otro.visita, noDeterminado + otro.noDeterminado, edades);
    }
}
