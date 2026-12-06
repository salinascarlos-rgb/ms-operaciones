package co.alumbrado.operaciones.infraestructura.jdbc;

import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.instante;
import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.ts;

import co.alumbrado.operaciones.aplicacion.ProyeccionReportes;
import co.alumbrado.operaciones.dominio.Asignable;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tabla reporte_asignable. Una orden APROBADA también deja el reporte fuera: ya se reparó y se cerró. */
@Repository
public class JdbcProyeccionReportes implements ProyeccionReportes {

    static final String PUNTO = "ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography";
    static final String PUNTO_POSTE_O_NULO = """
            CASE WHEN CAST(:plon AS double precision) IS NULL THEN NULL
                 ELSE ST_SetSRID(ST_MakePoint(CAST(:plon AS double precision), CAST(:plat AS double precision)), 4326)::geography
            END""";
    static final String CON_ORDEN_VIGENTE = """
            EXISTS (SELECT 1 FROM orden o WHERE o.reporte_id = ra.reporte_id
                    AND o.estado IN ('ASIGNADA', 'SUSPENDIDA', 'EN_REVISION', 'APROBADA'))""";

    private final JdbcClient jdbc;

    public JdbcProyeccionReportes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void registrarPrincipal(NuevoPrincipal p) {
        jdbc.sql("""
                        INSERT INTO reporte_asignable (reporte_id, radicado, ubicacion, poste_codigo, poste_ubicacion,
                                                       zona_id, prioridad, vence_en, version)
                        VALUES (:id, :radicado, %s, :poste, %s, :zona, :prioridad, :vence_en, :version)
                        ON CONFLICT (reporte_id) DO NOTHING
                        """.formatted(PUNTO, PUNTO_POSTE_O_NULO))
                .param("id", p.reporteId())
                .param("radicado", p.radicado())
                .param("lat", p.ubicacion().lat())
                .param("lon", p.ubicacion().lon())
                .param("poste", p.posteCodigo(), Types.VARCHAR)
                .param("plat", p.posteUbicacion() == null ? null : p.posteUbicacion().lat(), Types.DOUBLE)
                .param("plon", p.posteUbicacion() == null ? null : p.posteUbicacion().lon(), Types.DOUBLE)
                .param("zona", p.zonaId(), Types.INTEGER)
                .param("prioridad", p.prioridad().name())
                .param("vence_en", ts(p.venceEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("version", p.version())
                .update();
    }

    @Override
    public void sumarReportes(long principalId, int cantidad) {
        jdbc.sql("""
                        UPDATE reporte_asignable SET cantidad_reportes = GREATEST(1, cantidad_reportes + :n)
                        WHERE reporte_id = :id
                        """)
                .param("n", cantidad)
                .param("id", principalId)
                .update();
    }

    @Override
    public void identificarLuminaria(long reporteId, String posteCodigo, Punto poste) {
        jdbc.sql("UPDATE reporte_asignable SET poste_codigo = :poste, poste_ubicacion = " + PUNTO
                        + " WHERE reporte_id = :id")
                .param("poste", posteCodigo)
                .param("lat", poste.lat())
                .param("lon", poste.lon())
                .param("id", reporteId)
                .update();
    }

    @Override
    public void cambiarPrioridad(long reporteId, Prioridad prioridad, Instant venceEn) {
        jdbc.sql("UPDATE reporte_asignable SET prioridad = :prioridad, vence_en = :vence_en WHERE reporte_id = :id")
                .param("prioridad", prioridad.name())
                .param("vence_en", ts(venceEn), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("id", reporteId)
                .update();
    }

    @Override
    public void marcarNoAsignable(long reporteId) {
        jdbc.sql("UPDATE reporte_asignable SET asignable = false WHERE reporte_id = :id").param("id", reporteId).update();
    }

    @Override
    public void marcarAlerta(long reporteId, String alerta) {
        jdbc.sql("UPDATE reporte_asignable SET alerta = :alerta WHERE reporte_id = :id")
                .param("alerta", alerta)
                .param("id", reporteId)
                .update();
    }

    @Override
    public boolean existe(long reporteId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM reporte_asignable WHERE reporte_id = :id)")
                .param("id", reporteId).query(Boolean.class).single();
    }

    @Override
    public List<Asignable> asignablesDeZona(int zonaId) {
        return jdbc.sql("""
                        SELECT ra.reporte_id, ra.radicado, ra.prioridad, ra.vence_en, ra.cantidad_reportes,
                               ST_Y(ra.poste_ubicacion::geometry) AS lat, ST_X(ra.poste_ubicacion::geometry) AS lon
                        FROM reporte_asignable ra
                        WHERE ra.zona_id = :zona AND ra.asignable AND ra.poste_ubicacion IS NOT NULL
                          AND NOT %s
                        ORDER BY ra.reporte_id
                        """.formatted(CON_ORDEN_VIGENTE))
                .param("zona", zonaId)
                .query((rs, n) -> new Asignable(rs.getLong("reporte_id"), rs.getString("radicado"),
                        Prioridad.valueOf(rs.getString("prioridad")), instante(rs, "vence_en"),
                        rs.getInt("cantidad_reportes"), new Punto(rs.getDouble("lat"), rs.getDouble("lon"))))
                .list();
    }

    @Override
    public Optional<EstadoAsignable> bloquearPorRadicado(String radicado) {
        return jdbc.sql("""
                        SELECT ra.reporte_id, ra.radicado, ra.asignable,
                               ra.poste_ubicacion IS NOT NULL AS con_luminaria, %s AS con_orden
                        FROM reporte_asignable ra
                        WHERE ra.radicado = :radicado
                        FOR UPDATE OF ra
                        """.formatted(CON_ORDEN_VIGENTE))
                .param("radicado", radicado)
                .query((rs, n) -> new EstadoAsignable(rs.getLong("reporte_id"), rs.getString("radicado"),
                        rs.getBoolean("asignable"), rs.getBoolean("con_luminaria"), rs.getBoolean("con_orden")))
                .optional();
    }
}
