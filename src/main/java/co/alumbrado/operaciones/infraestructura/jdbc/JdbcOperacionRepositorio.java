package co.alumbrado.operaciones.infraestructura.jdbc;

import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.instante;
import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.ts;

import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.aplicacion.OperacionRepositorio;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoJornada;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.MotivoCancelacion;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tablas ruta, parada, orden, historial_orden y jornada. */
@Repository
public class JdbcOperacionRepositorio implements OperacionRepositorio {

    private static final String ACTIVAS = "('ASIGNADA', 'SUSPENDIDA', 'EN_REVISION')";

    private final JdbcClient jdbc;

    public JdbcOperacionRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---------- Rutas y paradas ----------

    @Override
    public long rutaDe(long cuadrillaId, LocalDate fecha) {
        jdbc.sql("INSERT INTO ruta (cuadrilla_id, fecha) VALUES (:c, :f) ON CONFLICT (cuadrilla_id, fecha) DO NOTHING")
                .param("c", cuadrillaId).param("f", fecha).update();
        return buscarRuta(cuadrillaId, fecha).orElseThrow();
    }

    @Override
    public Optional<Long> buscarRuta(long cuadrillaId, LocalDate fecha) {
        return jdbc.sql("SELECT id FROM ruta WHERE cuadrilla_id = :c AND fecha = :f")
                .param("c", cuadrillaId).param("f", fecha).query(Long.class).optional();
    }

    @Override
    public int ultimaPosicion(long rutaId) {
        return jdbc.sql("SELECT COALESCE(max(posicion), 0) FROM parada WHERE ruta_id = :r AND vigente")
                .param("r", rutaId).query(Integer.class).single();
    }

    @Override
    public void crearParada(long rutaId, long ordenId, int posicion) {
        // Si la orden ya estuvo en esa ruta y se retiró, vuelve a quedar vigente en la nueva posición.
        jdbc.sql("""
                        INSERT INTO parada (ruta_id, orden_id, posicion) VALUES (:r, :o, :p)
                        ON CONFLICT (ruta_id, orden_id)
                        DO UPDATE SET posicion = EXCLUDED.posicion, vigente = true, motivo_retiro = NULL
                        """)
                .param("r", rutaId).param("o", ordenId).param("p", posicion).update();
    }

    @Override
    public List<Long> retirarParadas(long ordenId, String motivoRetiro) {
        return jdbc.sql("""
                        UPDATE parada SET vigente = false, motivo_retiro = :motivo
                        WHERE orden_id = :o AND vigente
                        RETURNING ruta_id
                        """)
                .param("motivo", motivoRetiro).param("o", ordenId).query(Long.class).list();
    }

    @Override
    public void compactarPosiciones(long rutaId) {
        jdbc.sql("""
                        UPDATE parada p SET posicion = n.nueva
                        FROM (SELECT orden_id, row_number() OVER (ORDER BY posicion, orden_id) AS nueva
                              FROM parada WHERE ruta_id = :r AND vigente) n
                        WHERE p.ruta_id = :r AND p.orden_id = n.orden_id
                        """)
                .param("r", rutaId).update();
    }

    @Override
    public List<ParadaVista> paradasVigentes(long rutaId) {
        return jdbc.sql("""
                        SELECT p.posicion, o.id AS orden_id, o.version, o.estado, o.reporte_id, o.observacion_auditor,
                               ra.radicado, ra.prioridad,
                               ST_Y(COALESCE(ra.poste_ubicacion, ra.ubicacion)::geometry) AS lat,
                               ST_X(COALESCE(ra.poste_ubicacion, ra.ubicacion)::geometry) AS lon
                        FROM parada p
                        JOIN orden o ON o.id = p.orden_id
                        JOIN reporte_asignable ra ON ra.reporte_id = o.reporte_id
                        WHERE p.ruta_id = :r AND p.vigente
                        ORDER BY p.posicion
                        """)
                .param("r", rutaId)
                .query((rs, n) -> new ParadaVista(rs.getInt("posicion"), rs.getLong("orden_id"), rs.getInt("version"),
                        EstadoOrden.valueOf(rs.getString("estado")), rs.getLong("reporte_id"), rs.getString("radicado"),
                        new Punto(rs.getDouble("lat"), rs.getDouble("lon")), Prioridad.valueOf(rs.getString("prioridad")),
                        rs.getString("observacion_auditor")))
                .list();
    }

    // ---------- Órdenes ----------

    @Override
    public long crearOrden(long reporteId, long cuadrillaId) {
        return jdbc.sql("""
                        INSERT INTO orden (reporte_id, cuadrilla_id, estado) VALUES (:r, :c, 'ASIGNADA')
                        RETURNING id
                        """)
                .param("r", reporteId).param("c", cuadrillaId).query(Long.class).single();
    }

    @Override
    public Optional<Orden> bloquearOrden(long ordenId) {
        return jdbc.sql("SELECT id, reporte_id, cuadrilla_id, estado, version FROM orden WHERE id = :id FOR UPDATE")
                .param("id", ordenId).query((rs, n) -> orden(rs)).optional();
    }

    @Override
    public Optional<Orden> bloquearOrdenActivaDe(long reporteId) {
        return jdbc.sql("SELECT id, reporte_id, cuadrilla_id, estado, version FROM orden WHERE reporte_id = :r"
                        + " AND estado IN " + ACTIVAS + " FOR UPDATE")
                .param("r", reporteId).query((rs, n) -> orden(rs)).optional();
    }

    @Override
    public boolean tieneOrdenEnRevision(long reporteId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM orden WHERE reporte_id = :r AND estado = 'EN_REVISION')")
                .param("r", reporteId).query(Boolean.class).single();
    }

    @Override
    public int cambiarEstado(long ordenId, EstadoOrden nuevo, MotivoCancelacion motivo, int versionEsperada) {
        return jdbc.sql("""
                        UPDATE orden SET estado = :estado,
                               motivo_cancelacion = COALESCE(:motivo, motivo_cancelacion),
                               version = version + 1
                        WHERE id = :id AND version = :version
                        RETURNING version
                        """)
                .param("estado", nuevo.name())
                .param("motivo", motivo == null ? null : motivo.name(), Types.VARCHAR)
                .param("id", ordenId)
                .param("version", versionEsperada)
                .query(Integer.class)
                .optional()
                .orElseThrow(() -> ErrorDeNegocio.conflicto("CONFLICTO_CONCURRENTE",
                        "La orden cambió mientras se procesaba. Intente de nuevo.", String.valueOf(ordenId)));
    }

    @Override
    public void registrarHistorial(long ordenId, EstadoOrden anterior, EstadoOrden nuevo, String motivo,
                                   Identidad actor, Instant ocurridoEn) {
        jdbc.sql("""
                        INSERT INTO historial_orden (orden_id, estado_anterior, estado_nuevo, motivo, actor_id, actor_rol,
                                                     evento_origen_id, ocurrido_en)
                        VALUES (:orden, :anterior, :nuevo, :motivo, :actor_id, :actor_rol, :origen, :ocurrido_en)
                        """)
                .param("orden", ordenId)
                .param("anterior", anterior == null ? null : anterior.name(), Types.VARCHAR)
                .param("nuevo", nuevo.name())
                .param("motivo", motivo, Types.VARCHAR)
                .param("actor_id", actor.actorId())
                .param("actor_rol", actor.actorRol())
                .param("origen", actor.causationId() == null ? null : UUID.fromString(actor.causationId()), Types.OTHER)
                .param("ocurrido_en", ts(ocurridoEn), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    // ---------- Jornadas ----------

    @Override
    public EstadoJornada jornada(long cuadrillaId, LocalDate fecha) {
        return jdbc.sql("SELECT id, iniciada_en, finalizada_en FROM jornada WHERE cuadrilla_id = :c AND fecha = :f")
                .param("c", cuadrillaId).param("f", fecha)
                .query((rs, n) -> new EstadoJornada(rs.getLong("id"), instante(rs, "iniciada_en"),
                        instante(rs, "finalizada_en")))
                .optional()
                .orElse(EstadoJornada.SIN_INICIAR);
    }

    @Override
    public long iniciarJornada(long cuadrillaId, LocalDate fecha, Instant cuando) {
        // Si dos técnicos de la misma cuadrilla la inician a la vez, solo uno gana; el otro recibe 409.
        return jdbc.sql("""
                        INSERT INTO jornada (cuadrilla_id, fecha, iniciada_en) VALUES (:c, :f, :t)
                        ON CONFLICT (cuadrilla_id, fecha) DO UPDATE SET iniciada_en = EXCLUDED.iniciada_en
                        WHERE jornada.iniciada_en IS NULL
                        RETURNING id
                        """)
                .param("c", cuadrillaId).param("f", fecha)
                .param("t", ts(cuando), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> ErrorDeNegocio.conflicto("JORNADA_YA_INICIADA", "La jornada de hoy ya se inició.", null));
    }

    @Override
    public void finalizarJornada(long jornadaId, Instant cuando) {
        jdbc.sql("UPDATE jornada SET finalizada_en = :t WHERE id = :id AND finalizada_en IS NULL")
                .param("t", ts(cuando), Types.TIMESTAMP_WITH_TIMEZONE).param("id", jornadaId).update();
    }

    private static Orden orden(ResultSet rs) throws SQLException {
        return new Orden(rs.getLong("id"), rs.getLong("reporte_id"), rs.getLong("cuadrilla_id"),
                EstadoOrden.valueOf(rs.getString("estado")), rs.getInt("version"));
    }
}
