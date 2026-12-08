package co.alumbrado.operaciones.infraestructura.jdbc;

import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.ts;

import co.alumbrado.operaciones.aplicacion.VisitaRepositorio;
import co.alumbrado.operaciones.dominio.MotivoNoReparacion;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ResultadoVisita;
import java.sql.Types;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tablas visita y evidencia. Las alertas se guardan separadas por coma en visita.alertas. */
@Repository
public class JdbcVisitaRepositorio implements VisitaRepositorio {

    private final JdbcClient jdbc;

    public JdbcVisitaRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<VisitaGuardada> buscarPorOperacion(UUID idOperacion) {
        return jdbc.sql("SELECT id, orden_id, resultado, alertas FROM visita WHERE id_operacion = :op")
                .param("op", idOperacion)
                .query((rs, n) -> new VisitaGuardada(rs.getLong("id"), rs.getLong("orden_id"),
                        ResultadoVisita.valueOf(rs.getString("resultado")), aLista(rs.getString("alertas"))))
                .optional();
    }

    @Override
    public Optional<Long> idTecnico(String usuarioIdp) {
        return jdbc.sql("SELECT id FROM tecnico WHERE usuario_idp = :u")
                .param("u", usuarioIdp).query(Long.class).optional();
    }

    @Override
    public Optional<Punto> posteDeLaOrden(long ordenId) {
        return jdbc.sql("""
                        SELECT ST_Y(ra.poste_ubicacion::geometry) AS lat, ST_X(ra.poste_ubicacion::geometry) AS lon
                        FROM orden o JOIN reporte_asignable ra ON ra.reporte_id = o.reporte_id
                        WHERE o.id = :id AND ra.poste_ubicacion IS NOT NULL
                        """)
                .param("id", ordenId)
                .query((rs, n) -> new Punto(rs.getDouble("lat"), rs.getDouble("lon")))
                .optional();
    }

    @Override
    public long crear(NuevaVisita v) {
        return jdbc.sql("""
                        INSERT INTO visita (orden_id, tecnico_id, id_operacion, resultado, motivo_no_reparacion,
                                            observacion_tecnica, alertas, ocurrida_en)
                        VALUES (:orden, :tecnico, :op, :resultado, :motivo, :observacion, :alertas, :ocurrida)
                        RETURNING id
                        """)
                .param("orden", v.ordenId())
                .param("tecnico", v.tecnicoId())
                .param("op", v.idOperacion())
                .param("resultado", v.resultado().name())
                .param("motivo", v.motivo() == null ? null : v.motivo().name(), Types.VARCHAR)
                .param("observacion", v.observacion(), Types.VARCHAR)
                .param("alertas", v.alertas().isEmpty() ? null : String.join(",", v.alertas()), Types.VARCHAR)
                .param("ocurrida", ts(v.ocurridaEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(Long.class)
                .single();
    }

    @Override
    public void guardarEvidencia(long visitaId, EvidenciaGuardada e) {
        jdbc.sql("""
                        INSERT INTO evidencia (visita_id, clave_objeto, tipo, sha256, latitud, longitud, tomada_en)
                        VALUES (:visita, :clave, :tipo, :sha, :lat, :lon, :tomada)
                        """)
                .param("visita", visitaId)
                .param("clave", e.clave())
                .param("tipo", e.tipo().name())
                .param("sha", e.sha256())
                .param("lat", e.latitud(), Types.NUMERIC)
                .param("lon", e.longitud(), Types.NUMERIC)
                .param("tomada", ts(e.tomadaEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public void marcarSuspension(long ordenId, MotivoNoReparacion motivo) {
        jdbc.sql("UPDATE orden SET motivo_suspension = :m WHERE id = :id")
                .param("m", motivo.name()).param("id", ordenId).update();
    }

    private static List<String> aLista(String alertas) {
        return alertas == null || alertas.isBlank() ? List.of() : Arrays.asList(alertas.split(","));
    }
}
