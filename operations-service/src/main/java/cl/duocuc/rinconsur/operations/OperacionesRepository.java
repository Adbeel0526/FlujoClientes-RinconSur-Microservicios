package cl.duocuc.rinconsur.operations;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OperacionesRepository {

    record SesionBloqueada(Estado estado, long observadorId, OffsetDateTime inicio, OffsetDateTime fin, UUID accesoId) {}

    record RegistroGuardado(UUID sesionId, Categoria categoria, RangoEdad rangoEdad) {}

    private static final String RESUMEN = """
        SELECT s.*, a.nombre AS acceso, r.*, c.*
        FROM sesiones s JOIN accesos a ON a.id = s.acceso_id
        LEFT JOIN (
            SELECT sesion_id,
                SUM(CASE WHEN categoria = 'TRANSITO' THEN 1 ELSE 0 END) AS transito,
                SUM(CASE WHEN categoria = 'VISITA' THEN 1 ELSE 0 END) AS visita,
                SUM(CASE WHEN categoria = 'NO_DETERMINADO' THEN 1 ELSE 0 END) AS no_determinado,
                %s
            FROM registros GROUP BY sesion_id
        ) r ON r.sesion_id = s.id
        LEFT JOIN (
            SELECT sesion_id, %s FROM compradores GROUP BY sesion_id
        ) c ON c.sesion_id = s.id
        """.formatted(columnasEdad("visitas", "categoria = 'VISITA' AND "), columnasEdad("compradores", ""));

    private static String columnasEdad(String prefijo, String condicion) {
        return Arrays.stream(RangoEdad.values())
                .map(rango -> "SUM(CASE WHEN " + condicion + "rango_edad = '" + rango.name()
                        + "' THEN 1 ELSE 0 END) AS " + prefijo + "_" + rango.name())
                .collect(Collectors.joining(", "));
    }

    private final JdbcClient jdbc;

    public OperacionesRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Configuracion configuracion(String zona, boolean bloquear) {
        String sql = "SELECT apertura, cierre, minimo, maximo FROM configuracion WHERE id = 1";
        return jdbc.sql(bloquear ? sql + " FOR UPDATE" : sql)
                .query((fila, numero) -> new Configuracion(
                        fila.getObject("apertura", LocalTime.class),
                        fila.getObject("cierre", LocalTime.class),
                        fila.getInt("minimo"),
                        fila.getInt("maximo"),
                        zona
                ))
                .single();
    }

    public void actualizarHorario(HorarioRequest datos) {
        jdbc.sql("UPDATE configuracion SET apertura = ?, cierre = ?, minimo = ?, maximo = ? WHERE id = 1")
                .params(datos.apertura(), datos.cierre(), datos.minimo(), datos.maximo())
                .update();
    }

    public List<Acceso> accesos(boolean soloActivos) {
        return accesos(soloActivos ? Boolean.TRUE : null, "");
    }

    public List<Acceso> accesos(Boolean activo, String buscar) {
        String sql = """
            SELECT id, nombre, activo FROM accesos
            WHERE eliminado = FALSE AND (? IS NULL OR activo = ?) AND LOCATE(?, nombre_normalizado) > 0
            ORDER BY nombre_normalizado
            """;
        return jdbc.sql(sql)
                .param(1, activo, Types.BOOLEAN)
                .param(2, activo, Types.BOOLEAN)
                .param(3, buscar)
                .query((fila, numero) -> new Acceso(
                        UUID.fromString(fila.getString("id")),
                        fila.getString("nombre"),
                        fila.getBoolean("activo")
                ))
                .list();
    }

    public int guardarAcceso(Acceso acceso, String normalizado, boolean nuevo) {
        String sql = nuevo
                ? "INSERT INTO accesos(nombre, nombre_normalizado, activo, id) VALUES (?, ?, ?, ?)"
                : "UPDATE accesos SET nombre = ?, nombre_normalizado = ?, activo = ? WHERE id = ? AND eliminado = FALSE";

        return jdbc.sql(sql)
                .params(acceso.nombre(), normalizado, acceso.activo(), acceso.id().toString())
                .update();
    }

    public boolean accesoActivo(UUID id) {
        return jdbc.sql("SELECT activo FROM accesos WHERE id = ? AND eliminado = FALSE")
                .param(id.toString())
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    public boolean accesoEliminado(UUID id) {
        return jdbc.sql("SELECT eliminado FROM accesos WHERE id = ?")
                .param(id.toString()).query(Boolean.class).single();
    }

    public boolean accesoEnCurso(UUID id) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM sesiones WHERE acceso_id = ? AND estado = 'EN_CURSO')")
                .param(id.toString()).query(Boolean.class).single();
    }

    public boolean eliminarAcceso(UUID id) {
        return jdbc.sql("UPDATE accesos SET eliminado = TRUE, activo = FALSE WHERE id = ? AND eliminado = FALSE")
                .param(id.toString()).update() != 0;
    }

    public boolean existeSuperposicion(long observadorId, OffsetDateTime inicio, OffsetDateTime fin, UUID excluir) {
        return jdbc.sql("""
            SELECT EXISTS(SELECT 1 FROM sesiones
                WHERE observador_id = ? AND inicio < ? AND fin > ? AND id <> ? AND estado <> 'CANCELADA')
            """)
                .params(observadorId, utc(fin), utc(inicio), excluir.toString())
                .query(Boolean.class)
                .single();
    }

    public boolean tieneOtraSesionEnCurso(long observadorId, UUID excluir) {
        return jdbc.sql("""
            SELECT EXISTS(SELECT 1 FROM sesiones
                WHERE observador_id = ? AND id <> ? AND estado = 'EN_CURSO')
            """)
                .params(observadorId, excluir.toString())
                .query(Boolean.class)
                .single();
    }

    public void guardarSesion(
            UUID id,
            UUID accesoId,
            Usuario observador,
            OffsetDateTime inicio,
            OffsetDateTime fin,
            OffsetDateTime ahora,
            boolean nueva
    ) {
        String sql = nueva ? """
            INSERT INTO sesiones(acceso_id, observador_id, observador, inicio, fin, actualizada, id, estado)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'PROGRAMADA')
            """ : """
            UPDATE sesiones SET acceso_id = ?, observador_id = ?, observador = ?, inicio = ?, fin = ?, actualizada = ?
            WHERE id = ?
            """;
        jdbc.sql(sql)
                .params(
                        accesoId.toString(),
                        observador.id(),
                        observador.nombre(),
                        utc(inicio),
                        utc(fin),
                        utc(ahora),
                        id.toString()
                )
                .update();
    }

    public SesionBloqueada bloquearSesion(UUID id) {
        return jdbc.sql("SELECT estado, observador_id, inicio, fin, acceso_id FROM sesiones WHERE id = ? FOR UPDATE")
                .param(id.toString())
                .query((fila, numero) -> new SesionBloqueada(
                        Estado.valueOf(fila.getString("estado")),
                        fila.getLong("observador_id"),
                        fechaUtc(fila, "inicio"),
                        fechaUtc(fila, "fin"),
                        UUID.fromString(fila.getString("acceso_id"))
                ))
                .optional()
                .orElse(null);
    }

    public void actualizarEstado(UUID id, Estado estado, OffsetDateTime ahora) {
        jdbc.sql("UPDATE sesiones SET estado = ?, actualizada = ? WHERE id = ?")
                .params(estado.name(), utc(ahora), id.toString())
                .update();
    }

    public RegistroGuardado registro(UUID id) {
        return jdbc.sql("SELECT sesion_id, categoria, rango_edad FROM registros WHERE id = ?")
                .param(id.toString())
                .query((fila, numero) -> new RegistroGuardado(
                        UUID.fromString(fila.getString(1)),
                        Categoria.valueOf(fila.getString(2)),
                        fila.getString(3) == null ? null : RangoEdad.valueOf(fila.getString(3))
                ))
                .optional()
                .orElse(null);
    }

    public void insertarRegistro(UUID sesionId, RegistroRequest datos, OffsetDateTime ahora) {
        jdbc.sql("INSERT INTO registros (id, sesion_id, categoria, rango_edad, registrada) VALUES (?, ?, ?, ?, ?)")
                .params(datos.id().toString(), sesionId.toString(), datos.categoria().name())
                .param(4, datos.rangoEdad() == null ? null : datos.rangoEdad().name(), Types.VARCHAR)
                .param(5, utc(ahora))
                .update();
    }

    record CompraGuardada(Long cajeroId, RangoEdad rangoEdad, OffsetDateTime registrada) {}

    public CompraGuardada guardarComprador(long cajeroId, CompradorRequest datos, OffsetDateTime ahora) {
        jdbc.sql("""
            INSERT INTO compradores (id, cajero_id, rango_edad, registrada) VALUES (?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE id = id
            """)
                .params(datos.id().toString(), cajeroId, datos.rangoEdad().name(), utc(ahora))
                .update();
        return jdbc.sql("SELECT cajero_id, rango_edad, registrada FROM compradores WHERE id = ?")
                .param(datos.id().toString())
                .query((fila, numero) -> new CompraGuardada(fila.getObject("cajero_id", Long.class),
                        RangoEdad.valueOf(fila.getString("rango_edad")), fechaUtc(fila, "registrada")))
                .single();
    }

    record ObservacionesDelDia(Categoria categoria, RangoEdad rango, long cantidad) {}

    public List<ObservacionesDelDia> observacionesDelDia(OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.sql("""
            SELECT categoria, rango_edad, COUNT(*) AS cantidad
            FROM (
                SELECT categoria, rango_edad FROM registros
                WHERE registrada >= ? AND registrada < ?
                UNION ALL
                SELECT r.categoria, r.rango_edad FROM registros r JOIN sesiones s ON s.id = r.sesion_id
                WHERE r.registrada IS NULL AND s.inicio >= ? AND s.inicio < ?
            ) observaciones
            GROUP BY categoria, rango_edad
            """)
                .params(utc(desde), utc(hasta), utc(desde), utc(hasta))
                .query((fila, numero) -> new ObservacionesDelDia(Categoria.valueOf(fila.getString("categoria")),
                        fila.getString("rango_edad") == null ? null : RangoEdad.valueOf(fila.getString("rango_edad")),
                        fila.getLong("cantidad")))
                .list();
    }

    public List<ConteoCaja.Rango> compradoresDelDia(OffsetDateTime desde, OffsetDateTime hasta, Long cajeroId) {
        String filtro = cajeroId == null ? "" : " AND cajero_id = ?";
        var consulta = jdbc.sql("""
            SELECT rango_edad, COUNT(*) AS cantidad FROM compradores
            WHERE registrada >= ? AND registrada < ?
            """ + filtro + " GROUP BY rango_edad").params(utc(desde), utc(hasta));
        if (cajeroId != null) {
            consulta.param(cajeroId);
        }
        return consulta.query((fila, numero) -> new ConteoCaja.Rango(
                RangoEdad.valueOf(fila.getString("rango_edad")), fila.getLong("cantidad"))).list();
    }

    record SesionesDeJornada(long realizadas, long enCurso) {}

    public SesionesDeJornada sesionesDeJornada(OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.sql("""
            SELECT COUNT(CASE WHEN estado = 'FINALIZADA' THEN 1 END) AS realizadas,
                   COUNT(CASE WHEN estado = 'EN_CURSO' THEN 1 END) AS en_curso
            FROM sesiones
            WHERE inicio >= ? AND inicio < ? AND estado IN ('FINALIZADA', 'EN_CURSO')
            """)
                .params(utc(desde), utc(hasta))
                .query((fila, numero) -> new SesionesDeJornada(fila.getLong("realizadas"), fila.getLong("en_curso")))
                .single();
    }

    public List<Sesion> sesiones(Long observador, boolean historial) {
        String estados = historial ? " AND estado IN ('FINALIZADA', 'CANCELADA')" : "";
        String filtro = observador == null ? "WHERE 1 = 1" : "WHERE observador_id = ?";
        JdbcClient.StatementSpec consulta = jdbc.sql(RESUMEN + filtro + estados + " ORDER BY s.inicio DESC, s.id");
        if (observador != null) {
            consulta.param(observador);
        }

        return consulta.query(this::mapear).list();
    }

    public Sesion sesion(UUID id) {
        return jdbc.sql(RESUMEN + "WHERE s.id = ?")
                .param(id.toString())
                .query(this::mapear)
                .single();
    }

    private Sesion mapear(ResultSet fila, int numero) throws SQLException {
        return new Sesion(
                UUID.fromString(fila.getString("id")),
                UUID.fromString(fila.getString("acceso_id")),
                fila.getString("acceso"),
                fila.getLong("observador_id"),
                fila.getString("observador"),
                fechaUtc(fila, "inicio"),
                fechaUtc(fila, "fin"),
                Estado.valueOf(fila.getString("estado")),
                fechaUtc(fila, "actualizada"),
                new Conteo(
                        fila.getLong("transito"),
                        fila.getLong("visita"),
                        fila.getLong("no_determinado"),
                        conteoEdades(fila)
                )
        );
    }

    private List<ConteoEdad> conteoEdades(ResultSet fila) throws SQLException {
        var edades = new java.util.ArrayList<ConteoEdad>();
        for (RangoEdad rango : RangoEdad.values()) {
            edades.add(new ConteoEdad(rango, fila.getLong("visitas_" + rango.name()),
                    fila.getLong("compradores_" + rango.name())));
        }
        return List.copyOf(edades);
    }

    static OffsetDateTime fechaUtc(ResultSet fila, String columna) throws SQLException {
        return fila.getObject(columna, LocalDateTime.class).atOffset(ZoneOffset.UTC);
    }

    private static LocalDateTime utc(OffsetDateTime fecha) {
        return fecha.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
