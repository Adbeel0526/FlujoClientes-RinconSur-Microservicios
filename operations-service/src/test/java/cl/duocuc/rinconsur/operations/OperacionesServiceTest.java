package cl.duocuc.rinconsur.operations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OperacionesServiceTest {
    private static final OffsetDateTime AHORA = OffsetDateTime.parse("2026-11-20T08:00:00Z");
    private final OperacionesRepository datos = mock(OperacionesRepository.class);
    private final Identidad identidad = mock(Identidad.class);
    private final AuditoriaOperaciones auditoria = mock(AuditoriaOperaciones.class);
    private final Clock reloj = Clock.fixed(AHORA.toInstant(), ZoneOffset.UTC);
    private final OperacionesService servicio = new OperacionesService(datos, identidad, auditoria, "UTC", reloj);
    private final Usuario admin = new Usuario(1, "Admin", Rol.ADMINISTRADOR, true);
    private final Usuario supervisor = new Usuario(2, "Supervisor", Rol.SUPERVISOR, true);
    private final Usuario observador = new Usuario(3, "Observador", Rol.OBSERVADOR, true);
    private final LocalDate manana = LocalDate.now(reloj).plusDays(1);
    private final UUID acceso = UUID.randomUUID();
    private final UUID sesion = UUID.randomUUID();
    private final Configuracion jornada = new Configuracion(LocalTime.of(8, 0), LocalTime.of(22, 0), 30, 60, "UTC");

    @BeforeEach
    void preparar() {
        when(datos.configuracion(eq("UTC"), anyBoolean())).thenReturn(jornada);
        when(identidad.observador(observador.id())).thenReturn(observador);
        when(datos.accesoActivo(acceso)).thenReturn(true);
    }

    @Test
    void programaSesionDeTreintaMinutosYAudita() {
        var solicitud = programacion(8, 0, 8, 30);
        when(datos.sesion(any())).thenReturn(resumen(Estado.PROGRAMADA));
        assertEquals(Estado.PROGRAMADA, servicio.programar(supervisor, null, solicitud).estado());
        verify(datos).guardarSesion(any(), eq(acceso), eq(observador), any(), any(), any(), eq(true));
        verify(auditoria).guardar(eq(supervisor), eq(AccionAuditada.SESION_PROGRAMADA), any());
    }

    @Test
    void rechazaDuracionesFueraDelRango() {
        assertEquals("La sesión no puede durar menos de 30 minutos",
            assertThrows(ErrorOperacion.class, () -> servicio.programar(supervisor, null, programacion(8, 0, 8, 29))).getMessage());
        assertEquals("La sesión no puede durar más de 60 minutos",
            assertThrows(ErrorOperacion.class, () -> servicio.programar(supervisor, null, programacion(8, 0, 9, 1))).getMessage());
    }

    @Test
    void rechazaHorarioFueraDeJornadaYOrdenIncorrecto() {
        for (var solicitud : List.of(programacion(7, 59, 8, 30), programacion(21, 30, 22, 1),
                programacion(8, 30, 8, 0))) {
            assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ErrorOperacion.class, () -> servicio.programar(supervisor, null, solicitud)).getEstado());
        }
    }

    @Test
    void rechazaSuperposicionYAccesoInactivo() {
        when(datos.existeSuperposicion(anyLong(), any(), any(), any())).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT,
            assertThrows(ErrorOperacion.class,
                () -> servicio.programar(supervisor, null, programacion(8, 0, 9, 0))).getEstado());
        when(datos.accesoActivo(acceso)).thenReturn(false);
        assertEquals(HttpStatus.BAD_REQUEST,
            assertThrows(ErrorOperacion.class,
                () -> servicio.programar(supervisor, null, programacion(8, 0, 9, 0))).getEstado());
    }

    @Test
    void rechazaReprogramarEnOtroAccesoCuandoElObservadorEstaOcupado() {
        UUID otroAcceso = UUID.randomUUID();
        Programacion solicitud = new Programacion(otroAcceso, observador.id(),
                manana.atTime(10, 0), manana.atTime(10, 40));
        when(datos.accesoActivo(otroAcceso)).thenReturn(true);
        when(datos.bloquearSesion(sesion)).thenReturn(bloqueada(Estado.PROGRAMADA));
        when(datos.existeSuperposicion(observador.id(), manana.atTime(10, 0).atOffset(ZoneOffset.UTC),
                manana.atTime(10, 40).atOffset(ZoneOffset.UTC), sesion)).thenReturn(true);

        ErrorOperacion error = assertThrows(ErrorOperacion.class,
                () -> servicio.programar(supervisor, sesion, solicitud));

        assertEquals(HttpStatus.CONFLICT, error.getEstado());
        verify(datos, never()).guardarSesion(any(), any(), any(), any(), any(), any(), anyBoolean());
        verifyNoInteractions(auditoria);
    }

    @Test
    void soloSupervisorProgramaYAdministradorPuedeEditar() {
        var solicitud = programacion(8, 0, 9, 0);
        assertEquals(HttpStatus.FORBIDDEN,
            assertThrows(ErrorOperacion.class, () -> servicio.programar(admin, null, solicitud)).getEstado());
        when(datos.bloquearSesion(sesion)).thenReturn(bloqueada(Estado.PROGRAMADA));
        servicio.programar(admin, sesion, solicitud);
        verify(auditoria).guardar(admin, AccionAuditada.SESION_REPROGRAMADA, sesion);
    }

    @Test
    void permiteTransicionesDeSesionPropiaYCancelacion() {
        when(datos.bloquearSesion(sesion)).thenReturn(
            bloqueada(Estado.PROGRAMADA), bloqueada(Estado.EN_CURSO), bloqueada(Estado.PROGRAMADA));
        servicio.transicion(observador, sesion, Estado.EN_CURSO);
        servicio.transicion(observador, sesion, Estado.FINALIZADA);
        servicio.transicion(supervisor, sesion, Estado.CANCELADA);
        verify(auditoria).guardar(supervisor, AccionAuditada.SESION_CANCELADA, sesion);
    }

    @Test
    void permiteProgramarSesionesContiguasTrasComprobarLosIntervalosExactos() {
        var solicitud = programacion(18, 30, 19, 0);
        servicio.programar(supervisor, null, solicitud);
        verify(datos).existeSuperposicion(eq(observador.id()), eq(manana.atTime(18, 30).atOffset(ZoneOffset.UTC)),
                eq(manana.atTime(19, 0).atOffset(ZoneOffset.UTC)), any());
        verify(datos).guardarSesion(any(), eq(acceso), eq(observador), any(), any(), any(), eq(true));
    }

    @Test
    void impideIniciarORegistrarAntesDelHorarioProgramado() {
        var inicio = AHORA.plusMinutes(30);
        var reserva = new OperacionesRepository.SesionBloqueada(Estado.PROGRAMADA, observador.id(),
                inicio, inicio.plusMinutes(30), acceso);
        var enCurso = new OperacionesRepository.SesionBloqueada(Estado.EN_CURSO, observador.id(),
                inicio, inicio.plusMinutes(30), acceso);
        when(datos.bloquearSesion(sesion)).thenReturn(reserva, enCurso);
        assertEquals("La sesión comienza a las 08:30", assertThrows(ErrorOperacion.class,
                () -> servicio.transicion(observador, sesion, Estado.EN_CURSO)).getMessage());
        assertEquals("La sesión comienza a las 08:30", assertThrows(ErrorOperacion.class,
                () -> servicio.registrar(observador, sesion,
                        new RegistroRequest(UUID.randomUUID(), Categoria.TRANSITO, null))).getMessage());
        verify(datos, never()).actualizarEstado(any(), any(), any());
        verify(datos, never()).insertarRegistro(any(), any(), any());
    }

    @Test
    void rechazaIniciarSiUnaReservaPreexistenteSeSuperpone() {
        OperacionesRepository.SesionBloqueada reserva = bloqueada(Estado.PROGRAMADA);
        when(datos.bloquearSesion(sesion)).thenReturn(reserva);
        when(datos.existeSuperposicion(observador.id(), reserva.inicio(), reserva.fin(), sesion)).thenReturn(true);

        ErrorOperacion error = assertThrows(ErrorOperacion.class,
                () -> servicio.transicion(observador, sesion, Estado.EN_CURSO));

        assertEquals(HttpStatus.CONFLICT, error.getEstado());
        verify(datos, never()).actualizarEstado(any(), any(), any());
        verifyNoInteractions(auditoria);
    }

    @Test
    void registroRepetidoNoSeCuentaDosVeces() {
        var registro = new RegistroRequest(UUID.randomUUID(), Categoria.TRANSITO, RangoEdad.EDAD_60_80);
        when(datos.bloquearSesion(sesion)).thenReturn(bloqueada(Estado.EN_CURSO));
        servicio.registrar(observador, sesion, registro);
        when(datos.registro(registro.id())).thenReturn(
            new OperacionesRepository.RegistroGuardado(sesion, Categoria.TRANSITO, RangoEdad.EDAD_60_80));
        servicio.registrar(observador, sesion, registro);
        verify(datos, times(1)).insertarRegistro(sesion, registro, AHORA);
        var sinEdad = new RegistroRequest(UUID.randomUUID(), Categoria.TRANSITO, null);
        servicio.registrar(observador, sesion, sinEdad);
        verify(datos).insertarRegistro(sesion, sinEdad, AHORA);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ErrorOperacion.class, () -> servicio.registrar(
                observador, sesion, new RegistroRequest(UUID.randomUUID(), Categoria.VISITA, null))).getEstado());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ErrorOperacion.class,
            () -> servicio.registrar(observador, sesion,
                new RegistroRequest(registro.id(), Categoria.VISITA, RangoEdad.EDAD_60_80))).getEstado());
    }

    @Test
    void compradorDeTiendaConservaLaFechaYVerificaCajeroYRango() {
        var cajero = new Usuario(5, "Cajero", Rol.CAJERO, true);
        var otro = new Usuario(6, "Otra cajera", Rol.CAJERO, true);
        var solicitud = new CompradorRequest(UUID.randomUUID(), RangoEdad.EDAD_60_80);
        var guardado = new OperacionesRepository.CompraGuardada(cajero.id(), solicitud.rangoEdad(), AHORA);
        when(datos.guardarComprador(anyLong(), any(), eq(AHORA))).thenReturn(guardado);
        var esperado = new Comprador(solicitud.id(), cajero.id(), solicitud.rangoEdad(), AHORA);
        assertEquals(esperado, servicio.registrarComprador(cajero, solicitud));
        assertEquals(esperado, servicio.registrarComprador(cajero, solicitud));
        for (var usuario : List.of(admin, supervisor, observador)) {
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ErrorOperacion.class,
                    () -> servicio.registrarComprador(usuario, solicitud)).getEstado());
        }
        assertEquals(HttpStatus.CONFLICT, assertThrows(ErrorOperacion.class,
                () -> servicio.registrarComprador(otro, solicitud)).getEstado());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ErrorOperacion.class,
                () -> servicio.registrarComprador(cajero,
                        new CompradorRequest(solicitud.id(), RangoEdad.EDAD_45_59))).getEstado());
        verify(datos, never()).insertarRegistro(any(), any(), any());
        verify(datos, never()).bloquearSesion(any());
    }

    @Test
    void estadisticaDiariaAplicaFechaLocalYMarcaElExcesoPorRango() {
        var fecha = LocalDate.of(2026, 11, 20);
        var desde = OffsetDateTime.parse("2026-11-20T00:00:00-03:00");
        var hasta = desde.plusDays(1);
        var relojSantiago = Clock.fixed(java.time.Instant.parse("2026-11-21T01:00:00Z"), ZoneOffset.UTC);
        var santiago = new OperacionesService(datos, identidad, auditoria, "America/Santiago", relojSantiago);
        when(datos.observacionesDelDia(desde, hasta)).thenReturn(List.of(
                new OperacionesRepository.ObservacionesDelDia(Categoria.VISITA, RangoEdad.EDAD_60_80, 10),
                new OperacionesRepository.ObservacionesDelDia(Categoria.VISITA, null, 2),
                new OperacionesRepository.ObservacionesDelDia(Categoria.TRANSITO, null, 5),
                new OperacionesRepository.ObservacionesDelDia(Categoria.NO_DETERMINADO, RangoEdad.EDAD_60_80, 3)));
        when(datos.sesionesDeJornada(desde, hasta)).thenReturn(new OperacionesRepository.SesionesDeJornada(4, 2));
        when(datos.compradoresDelDia(desde, hasta, null)).thenReturn(List.of(
                new ConteoCaja.Rango(RangoEdad.EDAD_60_80, 3), new ConteoCaja.Rango(RangoEdad.EDAD_30_44, 1)));
        var cajero = new Usuario(5, "Caja", Rol.CAJERO, true);
        when(datos.compradoresDelDia(desde, hasta, cajero.id())).thenReturn(
                List.of(new ConteoCaja.Rango(RangoEdad.EDAD_60_80, 2)));

        var diario = santiago.estadisticaDiaria(supervisor, null);
        assertEquals(fecha, diario.fecha());
        assertEquals(12, diario.totalVisitas());
        assertEquals(5, diario.totalTransito());
        assertEquals(4, diario.totalCompradores());
        assertEquals(8, diario.totalNoCompradoresEstimados());
        assertEquals(2, diario.visitasSinRangoEdad());
        assertTrue(diario.inconsistenciaConteo());
        assertTrue(diario.porRangoEdad().contains(new EstadisticaDiaria.Rango(RangoEdad.EDAD_60_80, 10, 3, 7, false)));
        assertTrue(diario.porRangoEdad().contains(new EstadisticaDiaria.Rango(RangoEdad.EDAD_30_44, 0, 1, 0, true)));
        assertEquals(2, santiago.conteoCaja(cajero, fecha).totalCompradores());
        var jornada = santiago.dashboardCaja(cajero);
        assertEquals(new DashboardCaja(fecha, "America/Santiago", 4, 2, 20, 12, 5, 3, 4, 8, 2), jornada);
        for (var usuario : List.of(supervisor, admin, observador)) {
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ErrorOperacion.class,
                    () -> santiago.dashboardCaja(usuario)).getEstado());
        }
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ErrorOperacion.class,
                () -> santiago.estadisticaDiaria(cajero, fecha)).getEstado());
    }

    @Test
    void filtraYResumeSegunRol() {
        when(identidad.usuariosActivos()).thenReturn(List.of(supervisor, observador, admin));
        when(identidad.usuarios()).thenReturn(List.of(supervisor, observador, admin,
                new Usuario(5, "Caja", Rol.CAJERO, false)));
        when(datos.accesos(false)).thenReturn(List.of(new Acceso(acceso, "Acceso", true),
                new Acceso(UUID.randomUUID(), "Cerrado", false)));
        when(datos.sesiones(null, false)).thenReturn(List.of(resumen(Estado.PROGRAMADA)));
        assertEquals(List.of(new Observador(3, "Observador")), servicio.observadores(supervisor));
        assertEquals(1, servicio.dashboard(supervisor).porAcceso().size());
        assertEquals(3, servicio.dashboard(admin).usuariosActivos());
        assertEquals(new Dashboard.Directorio(1, 1, 1, 1, 3, 1, 1, 1), servicio.dashboard(admin).directorio());
        assertEquals(1L, servicio.dashboard(supervisor).jornada().programadas());
        assertNull(servicio.dashboard(supervisor).directorio());
        servicio.sesiones(observador, true);
        verify(datos).sesiones(3L, true);
    }

    @Test
    void administraAccesoConfiguracionYAuditoria() {
        assertEquals(jornada, servicio.configuracion(admin));
        assertEquals(jornada, servicio.configurar(admin, new HorarioRequest(jornada.apertura(), jornada.cierre(), 30, 60)));
        when(datos.guardarAcceso(any(), eq("entrada"), eq(true))).thenReturn(1);
        assertEquals("Entrada", servicio.guardarAcceso(admin, null, new AccesoRequest(" Entrada ", null)).nombre());
        servicio.accesos(observador, null, null);
        servicio.actividad(admin);
        verify(datos).accesos(true, "");
        verify(auditoria).recientes();

        when(datos.accesoEnCurso(acceso)).thenReturn(true, false);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ErrorOperacion.class,
                () -> servicio.eliminarAcceso(admin, acceso)).getEstado());
        verify(datos, never()).eliminarAcceso(acceso);
        when(datos.eliminarAcceso(acceso)).thenReturn(true);
        servicio.eliminarAcceso(admin, acceso);
        verify(auditoria).guardar(admin, AccionAuditada.ACCESO_ELIMINADO, acceso);
    }


    private Programacion programacion(int inicio, int minutoInicio, int fin, int minutoFin) {
        return new Programacion(acceso, observador.id(), manana.atTime(inicio, minutoInicio), manana.atTime(fin, minutoFin));
    }

    private OperacionesRepository.SesionBloqueada bloqueada(Estado estado) {
        return new OperacionesRepository.SesionBloqueada(estado, observador.id(),
                AHORA, AHORA.plusMinutes(40), acceso);
    }

    private Sesion resumen(Estado estado) {
        return new Sesion(sesion, acceso, "Entrada", observador.id(), observador.nombre(),
            AHORA, AHORA.plusMinutes(30), estado, AHORA, new Conteo());
    }
}
