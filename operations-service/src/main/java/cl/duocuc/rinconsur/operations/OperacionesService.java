package cl.duocuc.rinconsur.operations;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.EnumMap;
import org.springframework.transaction.annotation.Isolation;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OperacionesService {

    private static final java.time.format.DateTimeFormatter HORA = java.time.format.DateTimeFormatter.ofPattern("HH:mm");

    private final OperacionesRepository datos;
    private final Identidad identidad;
    private final AuditoriaOperaciones auditoria;
    private final ZoneId calendario;
    private final Clock reloj;

    @Autowired
    public OperacionesService(
            OperacionesRepository datos,
            Identidad identidad,
            AuditoriaOperaciones auditoria,
            @Value("${tienda.zona}") String zona
    ) {
        this(datos, identidad, auditoria, zona, Clock.systemUTC());
    }

    OperacionesService(
            OperacionesRepository datos,
            Identidad identidad,
            AuditoriaOperaciones auditoria,
            String zona,
            Clock reloj
    ) {
        this.datos = datos;
        this.identidad = identidad;
        this.auditoria = auditoria;
        calendario = ZoneId.of(zona);
        this.reloj = reloj.withZone(calendario);
    }

    public Configuracion configuracion(Usuario usuario) {
        exigir(usuario, Rol.ADMINISTRADOR, Rol.SUPERVISOR, Rol.OBSERVADOR);
        return datos.configuracion(calendario.getId(), false);
    }

    public List<Acceso> accesos(Usuario usuario, String buscar, Boolean activo) {
        exigir(usuario, Rol.ADMINISTRADOR, Rol.SUPERVISOR, Rol.OBSERVADOR);
        if (buscar != null && buscar.length() > 80) {
            throw invalido("La búsqueda no puede superar 80 caracteres");
        }
        if (usuario.rol() != Rol.ADMINISTRADOR && Boolean.FALSE.equals(activo)) {
            throw new ErrorOperacion(HttpStatus.FORBIDDEN, "Solo administración puede consultar accesos inactivos");
        }
        Boolean estado = usuario.rol() == Rol.ADMINISTRADOR ? activo : Boolean.TRUE;
        return datos.accesos(estado, buscar == null ? "" : buscar.strip().toLowerCase(Locale.ROOT));
    }

    @Transactional
    public void eliminarAcceso(Usuario usuario, UUID id) {
        exigir(usuario, Rol.ADMINISTRADOR);
        datos.configuracion(calendario.getId(), true);
        if (datos.accesoEnCurso(id)) {
            throw conflicto("El acceso tiene una sesión en curso");
        }
        if (!datos.eliminarAcceso(id)) {
            throw noExiste("Acceso inexistente");
        }
        auditoria.guardar(usuario, AccionAuditada.ACCESO_ELIMINADO, id);
    }

    public List<Observador> observadores(Usuario usuario) {
        exigir(usuario, Rol.SUPERVISOR, Rol.ADMINISTRADOR);

        return identidad.usuariosActivos()
                .stream()
                .filter(usuarioActivo -> usuarioActivo.rol() == Rol.OBSERVADOR)
                .sorted(Comparator.comparing(Usuario::nombre))
                .map(usuarioActivo -> new Observador(usuarioActivo.id(), usuarioActivo.nombre()))
                .toList();
    }

    @Transactional
    public Configuracion configurar(Usuario usuario, HorarioRequest horario) {
        exigir(usuario, Rol.ADMINISTRADOR);

        if (horario.apertura().getSecond() != 0
                || horario.apertura().getNano() != 0
                || horario.cierre().getSecond() != 0
                || horario.cierre().getNano() != 0) {
            throw invalido("Indica la apertura y el cierre con horas y minutos");
        }
        if (!horario.cierre().isAfter(horario.apertura())) {
            throw invalido("El cierre debe ser posterior a la apertura en el mismo día");
        }
        if (horario.maximo() < horario.minimo()) {
            throw invalido("La duración máxima debe ser igual o superior a la mínima");
        }
        if (horario.maximo() > Duration.between(horario.apertura(), horario.cierre()).toMinutes()) {
            throw invalido("La duración máxima debe caber dentro de la jornada laboral");
        }

        datos.configuracion(calendario.getId(), true);
        datos.actualizarHorario(horario);
        auditoria.guardar(usuario, AccionAuditada.CONFIGURACION_ACTUALIZADA, null);
        return configuracion(usuario);
    }

    @Transactional
    public Acceso guardarAcceso(Usuario usuario, UUID id, AccesoRequest solicitud) {
        exigir(usuario, Rol.ADMINISTRADOR);

        String nombre = solicitud.nombre().strip();
        String normalizado = nombre.toLowerCase(Locale.ROOT);
        if (nombre.isBlank() || normalizado.length() > 80) {
            throw invalido("El nombre del acceso es inválido");
        }
        if (id != null && solicitud.activo() == null) {
            throw invalido("Indica si el acceso está activo");
        }
        Acceso acceso = new Acceso(
                id == null ? UUID.randomUUID() : id,
                nombre,
                solicitud.activo() == null || solicitud.activo()
        );

        datos.configuracion(calendario.getId(), true);
        if (datos.guardarAcceso(acceso, normalizado, id == null) == 0) {
            throw noExiste("Acceso inexistente");
        }

        AccionAuditada accion = id == null ? AccionAuditada.ACCESO_CREADO : AccionAuditada.ACCESO_ACTUALIZADO;
        auditoria.guardar(usuario, accion, acceso.id());
        return acceso;
    }

    @Transactional
    public Sesion programar(Usuario usuario, UUID id, Programacion solicitud) {
        if (id == null) {
            exigir(usuario, Rol.SUPERVISOR);
        } else {
            exigir(usuario, Rol.SUPERVISOR, Rol.ADMINISTRADOR);
        }

        Usuario observador = identidad.observador(solicitud.observadorId());
        Configuracion horario = datos.configuracion(calendario.getId(), true);
        if (id != null) {
            comprobarEstado(bloquear(id).estado(), Estado.PROGRAMADA);
        }
        if (!datos.accesoActivo(solicitud.accesoId())) {
            throw invalido("Selecciona un acceso activo");
        }

        OffsetDateTime ahora = OffsetDateTime.now(reloj);
        OffsetDateTime inicio = convertirHora(solicitud.inicio());
        OffsetDateTime fin = convertirHora(solicitud.fin());
        validarHorario(horario, inicio, fin, ahora);

        UUID sesionId = id == null ? UUID.randomUUID() : id;
        if (datos.existeSuperposicion(observador.id(), inicio, fin, sesionId)) {
            throw conflicto("El observador ya tiene una sesión que se superpone con ese horario");
        }

        datos.guardarSesion(sesionId, solicitud.accesoId(), observador, inicio, fin, ahora, id == null);
        AccionAuditada accion = id == null ? AccionAuditada.SESION_PROGRAMADA : AccionAuditada.SESION_REPROGRAMADA;
        auditoria.guardar(usuario, accion, sesionId);
        return datos.sesion(sesionId);
    }

    public List<Sesion> sesiones(Usuario usuario, boolean historial) {
        exigir(usuario, Rol.ADMINISTRADOR, Rol.SUPERVISOR, Rol.OBSERVADOR);
        return datos.sesiones(usuario.rol() == Rol.OBSERVADOR ? usuario.id() : null, historial);
    }

    @Transactional
    public Sesion transicion(Usuario usuario, UUID id, Estado destino) {
        AccionAuditada accion = switch (destino) {
            case CANCELADA -> {
                exigir(usuario, Rol.SUPERVISOR, Rol.ADMINISTRADOR);
                datos.configuracion(calendario.getId(), true);
                comprobarEstado(bloquear(id).estado(), Estado.PROGRAMADA);
                yield AccionAuditada.SESION_CANCELADA;
            }
            case EN_CURSO, FINALIZADA -> {
                exigir(usuario, Rol.OBSERVADOR);
                // Usa el mismo bloqueo que la programación antes de leer o cambiar una sesión.
                datos.configuracion(calendario.getId(), true);
                OperacionesRepository.SesionBloqueada sesion = bloquearPropia(usuario, id);
                if (destino == Estado.FINALIZADA) {
                    comprobarEstado(sesion.estado(), Estado.EN_CURSO);
                    yield AccionAuditada.SESION_FINALIZADA;
                }
                comprobarEstado(sesion.estado(), Estado.PROGRAMADA);
                if (datos.accesoEliminado(sesion.accesoId())) {
                    throw conflicto("El acceso fue eliminado. Solicita reprogramar la sesión");
                }
                OffsetDateTime ahora = OffsetDateTime.now(reloj);
                comprobarHoraInicio(sesion.inicio(), ahora);
                if (datos.tieneOtraSesionEnCurso(usuario.id(), id)) {
                    throw conflicto("Tienes otra sesión en curso");
                }
                if (datos.existeSuperposicion(usuario.id(), sesion.inicio(), sesion.fin(), id)) {
                    throw conflicto("El horario se superpone con otra sesión asignada");
                }
                yield AccionAuditada.SESION_INICIADA;
            }
            case PROGRAMADA -> throw invalido("Para programar usa el formulario de sesiones");
        };

        datos.actualizarEstado(id, destino, OffsetDateTime.now(reloj));
        auditoria.guardar(usuario, accion, id);
        return datos.sesion(id);
    }

    @Transactional
    public Sesion registrar(Usuario usuario, UUID id, RegistroRequest registro) {
        exigir(usuario, Rol.OBSERVADOR);
        var sesion = bloquearPropia(usuario, id);
        OperacionesRepository.RegistroGuardado anterior = datos.registro(registro.id());
        if (anterior != null) {
            if (!anterior.sesionId().equals(id) || anterior.categoria() != registro.categoria()
                    || anterior.rangoEdad() != registro.rangoEdad()) {
                throw conflicto("El identificador del registro ya está en uso");
            }
        } else {
            OffsetDateTime ahora = OffsetDateTime.now(reloj);
            comprobarHoraInicio(sesion.inicio(), ahora);
            comprobarEstado(sesion.estado(), Estado.EN_CURSO);
            if (registro.categoria() == Categoria.VISITA && registro.rangoEdad() == null) {
                throw invalido("Debes seleccionar un rango de edad");
            }
            datos.insertarRegistro(id, registro, ahora);
            datos.actualizarEstado(id, sesion.estado(), ahora);
        }
        return datos.sesion(id);
    }

    @Transactional
    public Comprador registrarComprador(Usuario usuario, CompradorRequest solicitud) {
        exigir(usuario, Rol.CAJERO);
        var guardado = datos.guardarComprador(usuario.id(), solicitud, OffsetDateTime.now(reloj));
        if (guardado.cajeroId() == null || guardado.cajeroId() != usuario.id()
                || guardado.rangoEdad() != solicitud.rangoEdad()) {
            throw conflicto("El identificador del comprador ya está en uso");
        }
        return new Comprador(solicitud.id(), usuario.id(), guardado.rangoEdad(), guardado.registrada());
    }

    public ConteoCaja conteoCaja(Usuario usuario, LocalDate fecha) {
        exigir(usuario, Rol.CAJERO);
        LocalDate dia = fecha == null ? LocalDate.now(reloj) : fecha;
        var conteo = compras(dia, usuario.id());
        var rangos = Arrays.stream(RangoEdad.values())
                .map(rango -> new ConteoCaja.Rango(rango, conteo.getOrDefault(rango, 0L)))
                .toList();
        return new ConteoCaja(dia, calendario.getId(), usuario.id(),
                rangos.stream().mapToLong(ConteoCaja.Rango::compradores).sum(), rangos);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EstadisticaDiaria estadisticaDiaria(Usuario usuario, LocalDate fecha) {
        exigir(usuario, Rol.ADMINISTRADOR, Rol.SUPERVISOR);
        LocalDate dia = fecha == null ? LocalDate.now(reloj) : fecha;
        return estadisticaDiaria(dia, datos.observacionesDelDia(inicioDia(dia), inicioDia(dia.plusDays(1))));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardCaja dashboardCaja(Usuario usuario) {
        exigir(usuario, Rol.CAJERO);
        LocalDate dia = LocalDate.now(reloj);
        OffsetDateTime desde = inicioDia(dia);
        OffsetDateTime hasta = inicioDia(dia.plusDays(1));
        var observaciones = datos.observacionesDelDia(desde, hasta);
        var estadistica = estadisticaDiaria(dia, observaciones);
        var sesiones = datos.sesionesDeJornada(desde, hasta);
        return new DashboardCaja(dia, calendario.getId(), sesiones.realizadas(), sesiones.enCurso(),
                estadistica.totalPersonasRegistradas(), estadistica.totalVisitas(), estadistica.totalTransito(),
                estadistica.totalNoDeterminados(),
                estadistica.totalCompradores(), estadistica.totalNoCompradoresEstimados(),
                conteoCaja(usuario, dia).totalCompradores());
    }

    private EstadisticaDiaria estadisticaDiaria(LocalDate dia,
            List<OperacionesRepository.ObservacionesDelDia> observaciones) {
        var visitas = new EnumMap<RangoEdad, Long>(RangoEdad.class);
        long transito = 0;
        long noDeterminados = 0;
        long sinRango = 0;
        for (var fila : observaciones) {
            if (fila.categoria() == Categoria.TRANSITO) {
                transito += fila.cantidad();
            } else if (fila.categoria() == Categoria.NO_DETERMINADO) {
                noDeterminados += fila.cantidad();
            } else if (fila.rango() == null) {
                sinRango += fila.cantidad();
            } else {
                visitas.put(fila.rango(), fila.cantidad());
            }
        }

        var compras = compras(dia, null);
        var edades = Arrays.stream(RangoEdad.values()).map(rango -> {
            long observadas = visitas.getOrDefault(rango, 0L);
            long compradores = compras.getOrDefault(rango, 0L);
            return new EstadisticaDiaria.Rango(rango, observadas, compradores,
                    Math.max(0, observadas - compradores), compradores > observadas);
        }).toList();

        long totalVisitas = sinRango + edades.stream().mapToLong(EstadisticaDiaria.Rango::visitas).sum();
        long totalCompras = edades.stream().mapToLong(EstadisticaDiaria.Rango::compradores).sum();
        return new EstadisticaDiaria(dia, calendario.getId(), totalVisitas + transito + noDeterminados,
                totalVisitas, transito, noDeterminados, totalCompras,
                Math.max(0, totalVisitas - totalCompras), sinRango,
                edades.stream().anyMatch(EstadisticaDiaria.Rango::inconsistenciaConteo), edades);
    }

    private Map<RangoEdad, Long> compras(LocalDate dia, Long cajeroId) {
        return datos.compradoresDelDia(inicioDia(dia), inicioDia(dia.plusDays(1)), cajeroId).stream()
                .collect(Collectors.toMap(ConteoCaja.Rango::rangoEdad, ConteoCaja.Rango::compradores));
    }

    private OffsetDateTime inicioDia(LocalDate dia) {
        if (dia.getYear() < 1001 || dia.getYear() > 9998) {
            throw invalido("La fecha está fuera del intervalo permitido");
        }
        return dia.atStartOfDay(calendario).toOffsetDateTime();
    }

    public List<Actividad> actividad(Usuario usuario) {
        exigir(usuario, Rol.ADMINISTRADOR);
        return auditoria.recientes();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard dashboard(Usuario usuario) {
        List<Sesion> sesiones = sesiones(usuario, false);
        Map<Estado, Integer> estados = sesiones.stream()
                .collect(Collectors.groupingBy(Sesion::estado, Collectors.summingInt(sesion -> 1)));

        boolean administrador = usuario.rol() == Rol.ADMINISTRADOR;
        boolean supervisor = usuario.rol() == Rol.SUPERVISOR;
        List<Usuario> usuarios = administrador ? identidad.usuarios() : List.of();
        List<Usuario> activos = usuarios.stream().filter(Usuario::activo).toList();
        List<Acceso> accesos = administrador ? datos.accesos(false) : List.of();
        int accesosActivos = (int) accesos.stream().filter(Acceso::activo).count();

        LocalDate dia = LocalDate.now(reloj);
        Dashboard.Jornada jornada = null;
        if (administrador || supervisor) {
            Map<Estado, Long> estadosDelDia = sesiones.stream()
                    .filter(s -> s.inicio().atZoneSameInstant(calendario).toLocalDate().equals(dia))
                    .collect(Collectors.groupingBy(Sesion::estado, Collectors.counting()));
            jornada = new Dashboard.Jornada(
                    estadisticaDiaria(dia, datos.observacionesDelDia(inicioDia(dia), inicioDia(dia.plusDays(1)))),
                    estadosDelDia.getOrDefault(Estado.PROGRAMADA, 0L), estadosDelDia.getOrDefault(Estado.EN_CURSO, 0L),
                    estadosDelDia.getOrDefault(Estado.FINALIZADA, 0L));
        }

        Dashboard.Directorio directorio = null;
        if (administrador) {
            Map<Rol, Long> porRol = usuarios.stream().collect(Collectors.groupingBy(Usuario::rol, Collectors.counting()));
            directorio = new Dashboard.Directorio(porRol.getOrDefault(Rol.ADMINISTRADOR, 0L),
                    porRol.getOrDefault(Rol.SUPERVISOR, 0L), porRol.getOrDefault(Rol.OBSERVADOR, 0L),
                    porRol.getOrDefault(Rol.CAJERO, 0L), activos.size(), usuarios.size() - activos.size(),
                    accesosActivos, accesos.size() - accesosActivos);
        }

        return new Dashboard(
                sesiones.size(),
                estados.getOrDefault(Estado.PROGRAMADA, 0),
                estados.getOrDefault(Estado.EN_CURSO, 0),
                estados.getOrDefault(Estado.FINALIZADA, 0),
                estados.getOrDefault(Estado.CANCELADA, 0),
                total(sesiones),
                supervisor ? agrupar(sesiones, sesion -> sesion.accesoId().toString(), Sesion::acceso) : List.of(),
                supervisor ? agrupar(sesiones, sesion -> Long.toString(sesion.observadorId()), Sesion::observador) : List.of(),
                administrador ? activos.size() : null,
                administrador ? (int) activos.stream().filter(activo -> activo.rol() == Rol.OBSERVADOR).count() : null,
                administrador ? (int) activos.stream().filter(activo -> activo.rol() == Rol.SUPERVISOR).count() : null,
                administrador ? accesosActivos : null,
                administrador ? sesiones.stream()
                        .sorted(Comparator.comparing(Sesion::actualizada).reversed())
                        .limit(10)
                        .toList() : List.of(),
                jornada, directorio
        );
    }

    private List<Estadistica> agrupar(
            List<Sesion> sesiones,
            Function<Sesion, String> id,
            Function<Sesion, String> nombre
    ) {
        Map<String, List<Sesion>> grupos = sesiones.stream()
                .collect(Collectors.groupingBy(id));

        return grupos.entrySet()
                .stream()
                .map(grupo -> new Estadistica(
                        grupo.getKey(),
                        nombre.apply(grupo.getValue().getFirst()),
                        grupo.getValue().size(),
                        total(grupo.getValue())
                ))
                .sorted(Comparator.comparing(Estadistica::nombre))
                .toList();
    }

    private Conteo total(List<Sesion> sesiones) {
        return sesiones.stream()
                .map(Sesion::conteo)
                .reduce(new Conteo(), Conteo::plus);
    }

    private OffsetDateTime convertirHora(LocalDateTime hora) {
        List<ZoneOffset> desfases = calendario.getRules().getValidOffsets(hora);
        if (desfases.size() != 1) {
            throw invalido("La hora elegida es ambigua o inexistente en la zona de la tienda");
        }
        return hora.atOffset(desfases.getFirst());
    }

    private void comprobarHoraInicio(OffsetDateTime inicio, OffsetDateTime ahora) {
        if (ahora.isBefore(inicio)) {
            throw conflicto("La sesión comienza a las " + inicio.atZoneSameInstant(calendario).format(HORA));
        }
    }

    private void validarHorario(Configuracion horario, OffsetDateTime inicio, OffsetDateTime fin, OffsetDateTime ahora) {
        if (!inicio.isAfter(ahora)) {
            throw invalido("La fecha y hora de inicio deben estar en el futuro");
        }
        if (!fin.isAfter(inicio)) {
            throw invalido("El fin debe ser posterior al inicio");
        }
        if (!inicio.toLocalDate().equals(fin.toLocalDate())
                || inicio.toLocalTime().isBefore(horario.apertura())
                || fin.toLocalTime().isAfter(horario.cierre())) {
            throw invalido("La sesión debe quedar dentro del horario laboral de "
                    + horario.apertura() + " a " + horario.cierre());
        }

        Duration duracion = Duration.between(inicio, fin);
        if (duracion.compareTo(Duration.ofMinutes(horario.minimo())) < 0) {
            throw invalido("La sesión no puede durar menos de " + horario.minimo() + " minutos");
        }
        if (duracion.compareTo(Duration.ofMinutes(horario.maximo())) > 0) {
            throw invalido("La sesión no puede durar más de " + horario.maximo() + " minutos");
        }
    }

    private OperacionesRepository.SesionBloqueada bloquear(UUID id) {
        OperacionesRepository.SesionBloqueada sesion = datos.bloquearSesion(id);
        if (sesion == null) {
            throw noExiste("Sesión inexistente");
        }
        return sesion;
    }

    private OperacionesRepository.SesionBloqueada bloquearPropia(Usuario usuario, UUID id) {
        OperacionesRepository.SesionBloqueada sesion = bloquear(id);
        if (sesion.observadorId() != usuario.id()) {
            throw noExiste("Sesión inexistente");
        }
        return sesion;
    }

    private void comprobarEstado(Estado actual, Estado requerido) {
        if (actual != requerido) {
            throw conflicto("La sesión está en estado " + actual);
        }
    }

    private void exigir(Usuario usuario, Rol... roles) {
        if (Arrays.stream(roles).noneMatch(rol -> rol == usuario.rol())) {
            throw new ErrorOperacion(HttpStatus.FORBIDDEN, "Tu rol no permite esta operación");
        }
    }

    private ErrorOperacion invalido(String mensaje) {
        return new ErrorOperacion(HttpStatus.BAD_REQUEST, mensaje);
    }

    private ErrorOperacion conflicto(String mensaje) {
        return new ErrorOperacion(HttpStatus.CONFLICT, mensaje);
    }

    private ErrorOperacion noExiste(String mensaje) {
        return new ErrorOperacion(HttpStatus.NOT_FOUND, mensaje);
    }
}
