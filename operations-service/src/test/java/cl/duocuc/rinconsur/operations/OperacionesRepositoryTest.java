package cl.duocuc.rinconsur.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class OperacionesRepositoryTest {
    private static final Usuario EVA = new Usuario(7, "Eva", Rol.OBSERVADOR, true);
    private static final OffsetDateTime INICIO = OffsetDateTime.parse("2026-05-10T09:00:00-04:00");
    private static final OffsetDateTime FIN = INICIO.plusHours(1);
    private SingleConnectionDataSource base;
    private OperacionesRepository repositorio;

    @BeforeEach
    void prepararBase() {
        base = new SingleConnectionDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "", true);
        new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V1__operaciones.sql"),
                new ClassPathResource("db/migration/V2__auditoria_operaciones.sql"),
                new ClassPathResource("db/migration/V3__limites_jornada.sql"),
                new ClassPathResource("db/migration/V5__edades_y_compradores.sql"),
                new ClassPathResource("db/migration/V6__caja_diaria_y_eliminacion_accesos.sql"))
                .execute(base);
        repositorio = new OperacionesRepository(JdbcClient.create(base));
    }

    @AfterEach
    void cerrarBase() {
        if (base != null) {
            base.destroy();
        }
    }

    @Test
    void persisteLaConfiguracionYFiltraAccesosActivosEnOrden() {
        var horario = new HorarioRequest(LocalTime.of(7, 0), LocalTime.of(19, 0), 25, 90);
        repositorio.actualizarHorario(horario);
        assertThat(repositorio.configuracion("America/Santiago", true))
                .isEqualTo(new Configuracion(horario.apertura(), horario.cierre(), 25, 90, "America/Santiago"));

        var sur = new Acceso(UUID.randomUUID(), "Sur", true);
        var norte = new Acceso(UUID.randomUUID(), "Norte", true);
        assertThat(repositorio.guardarAcceso(sur, "sur", true)).isEqualTo(1);
        assertThat(repositorio.guardarAcceso(norte, "norte", true)).isEqualTo(1);
        assertThat(repositorio.accesos(true)).containsExactly(norte, sur);

        var cerrado = new Acceso(norte.id(), norte.nombre(), false);
        assertThat(repositorio.guardarAcceso(cerrado, "norte", false)).isEqualTo(1);
        assertThat(repositorio.accesoActivo(norte.id())).isFalse();
        assertThat(repositorio.accesos(true)).containsExactly(sur);
        assertThat(repositorio.accesos(false)).containsExactly(cerrado, sur);
    }

    @Test
    void detectaSolapamientosYExcluyeLaSesionEditadaOLasCanceladas() {
        var sesion = crearSesion(EVA);
        UUID otra = UUID.randomUUID();
        assertThat(repositorio.existeSuperposicion(EVA.id(), INICIO.plusMinutes(15), FIN, otra)).isTrue();
        assertThat(repositorio.existeSuperposicion(EVA.id(), INICIO, FIN, sesion.id())).isFalse();
        assertThat(repositorio.existeSuperposicion(EVA.id(), FIN, FIN.plusHours(1), otra)).isFalse();

        repositorio.guardarSesion(sesion.id(), sesion.accesoId(), EVA, FIN, FIN.plusHours(1), FIN, false);
        assertThat(repositorio.bloquearSesion(sesion.id()).inicio()).isEqualTo(FIN.withOffsetSameInstant(ZoneOffset.UTC));
        repositorio.actualizarEstado(sesion.id(), Estado.CANCELADA, FIN);
        assertThat(repositorio.existeSuperposicion(EVA.id(), FIN, FIN.plusHours(1), otra)).isFalse();
        assertThat(repositorio.sesiones(EVA.id(), true)).extracting(Sesion::estado).containsExactly(Estado.CANCELADA);
        assertThat(repositorio.eliminarAcceso(sesion.accesoId())).isTrue();
        assertThat(repositorio.accesos(false)).isEmpty();
        assertThat(repositorio.sesion(sesion.id()).acceso()).isEqualTo(sesion.acceso());
    }

    @Test
    void agregaConteosPorCategoriaYFiltraElHistorialPorObservador() {
        var sesion = crearSesion(EVA);
        var otra = crearSesion(new Usuario(8, "Ana", Rol.OBSERVADOR, true));
        assertThat(sesion.conteo()).isEqualTo(new Conteo(0, 0, 0));
        assertThat(sesion.inicio()).isEqualTo(INICIO.withOffsetSameInstant(ZoneOffset.UTC));

        var visita = new RegistroRequest(UUID.randomUUID(), Categoria.VISITA, RangoEdad.EDAD_60_80);
        repositorio.insertarRegistro(sesion.id(), visita, INICIO);
        repositorio.insertarRegistro(sesion.id(), new RegistroRequest(UUID.randomUUID(), Categoria.TRANSITO, null), INICIO);
        JdbcClient.create(base).sql("INSERT INTO registros (id, sesion_id, categoria) VALUES (?, ?, 'VISITA')")
                .params(UUID.randomUUID().toString(), sesion.id().toString()).update();
        var comprador = new CompradorRequest(UUID.randomUUID(), RangoEdad.EDAD_60_80);
        JdbcClient.create(base).sql("""
                INSERT INTO compradores (id, sesion_id, rango_edad, registrada) VALUES (?, ?, ?, ?)
                """).params(UUID.randomUUID().toString(), sesion.id().toString(), "EDAD_60_80",
                        INICIO.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()).update();
        var compra = repositorio.guardarComprador(9, comprador, INICIO);
        assertThat(compra.registrada()).isEqualTo(INICIO.toInstant().atOffset(ZoneOffset.UTC));
        assertThat(repositorio.guardarComprador(10, comprador, INICIO.plusMinutes(1))).isEqualTo(compra);
        assertThat(repositorio.compradoresDelDia(INICIO, FIN, null))
                .containsExactly(new ConteoCaja.Rango(RangoEdad.EDAD_60_80, 2));
        assertThat(repositorio.compradoresDelDia(INICIO, FIN, 9L))
                .containsExactly(new ConteoCaja.Rango(RangoEdad.EDAD_60_80, 1));
        assertThat(repositorio.observacionesDelDia(INICIO, FIN)).containsExactlyInAnyOrder(
                new OperacionesRepository.ObservacionesDelDia(Categoria.VISITA, RangoEdad.EDAD_60_80, 1),
                new OperacionesRepository.ObservacionesDelDia(Categoria.VISITA, null, 1),
                new OperacionesRepository.ObservacionesDelDia(Categoria.TRANSITO, null, 1));
        assertThat(repositorio.registro(visita.id()))
                .isEqualTo(new OperacionesRepository.RegistroGuardado(sesion.id(), Categoria.VISITA, RangoEdad.EDAD_60_80));
        var conteo = repositorio.sesion(sesion.id()).conteo();
        assertThat(conteo.getTotalVisitas()).isEqualTo(2);
        assertThat(conteo.getTotalCompradores()).isEqualTo(1);
        assertThat(conteo.getVisitasSinRangoEdad()).isEqualTo(1);
        assertThat(conteo.porRangoEdad()).contains(new ConteoEdad(RangoEdad.EDAD_60_80, 1, 1));
        assertThat(repositorio.sesion(otra.id()).conteo().getTotalCompradores()).isZero();
        assertThat(repositorio.sesiones(null, false)).extracting(Sesion::id)
                .containsExactlyInAnyOrder(sesion.id(), otra.id());
        assertThat(repositorio.sesiones(EVA.id(), true)).isEmpty();
    }

    @Test
    void distingueOcupacionEnCursoDeUnaSesionFinalizada() {
        var sesion = crearSesion(EVA);
        UUID otra = UUID.randomUUID();
        repositorio.actualizarEstado(sesion.id(), Estado.EN_CURSO, INICIO);
        assertThat(repositorio.sesionesDeJornada(INICIO, FIN))
                .isEqualTo(new OperacionesRepository.SesionesDeJornada(0, 1));
        assertThat(repositorio.sesionesDeJornada(INICIO.minusDays(1), INICIO))
                .isEqualTo(new OperacionesRepository.SesionesDeJornada(0, 0));
        assertThat(repositorio.tieneOtraSesionEnCurso(EVA.id(), otra)).isTrue();
        assertThat(repositorio.tieneOtraSesionEnCurso(EVA.id(), sesion.id())).isFalse();

        repositorio.actualizarEstado(sesion.id(), Estado.FINALIZADA, FIN);
        assertThat(repositorio.sesionesDeJornada(INICIO, FIN))
                .isEqualTo(new OperacionesRepository.SesionesDeJornada(1, 0));
        assertThat(repositorio.tieneOtraSesionEnCurso(EVA.id(), otra)).isFalse();
    }

    private Sesion crearSesion(Usuario observador) {
        var acceso = new Acceso(UUID.randomUUID(), "Acceso " + observador.id(), true);
        repositorio.guardarAcceso(acceso, "acceso " + observador.id(), true);
        UUID id = UUID.randomUUID();
        repositorio.guardarSesion(id, acceso.id(), observador, INICIO, FIN, INICIO, true);
        return repositorio.sesion(id);
    }
}
