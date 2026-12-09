package co.alumbrado.operaciones.infraestructura.jdbc;

import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.instante;
import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.ts;

import co.alumbrado.operaciones.aplicacion.ReasignacionRepositorio;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tabla reasignacion y los cambios de cuadrilla de una orden. */
@Repository
public class JdbcReasignacionRepositorio implements ReasignacionRepositorio {

    private final JdbcClient jdbc;

    public JdbcReasignacionRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Ruta> buscarRuta(long rutaId) {
        return jdbc.sql("SELECT id, cuadrilla_id, fecha FROM ruta WHERE id = :id")
                .param("id", rutaId)
                .query((rs, n) -> new Ruta(rs.getLong("id"), rs.getLong("cuadrilla_id"),
                        rs.getObject("fecha", LocalDate.class)))
                .optional();
    }

    @Override
    public int cambiarCuadrilla(long ordenId, long cuadrillaId, int versionEsperada) {
        return jdbc.sql("""
                        UPDATE orden SET cuadrilla_id = :c, version = version + 1
                        WHERE id = :id AND version = :version
                        RETURNING version
                        """)
                .param("c", cuadrillaId).param("id", ordenId).param("version", versionEsperada)
                .query(Integer.class)
                .optional()
                .orElseThrow(() -> ErrorDeNegocio.conflicto("CONFLICTO_CONCURRENTE",
                        "La orden cambió mientras se procesaba. Intente de nuevo.", String.valueOf(ordenId)));
    }

    @Override
    public void registrar(long ordenId, long cuadrillaAnteriorId, long cuadrillaNuevaId, long rutaNuevaId,
                          int versionAnterior, String actorId, Instant cuando) {
        jdbc.sql("""
                        INSERT INTO reasignacion (orden_id, cuadrilla_anterior_id, cuadrilla_nueva_id, ruta_nueva_id,
                                                  version_orden_anterior, actor_id, reasignada_en)
                        VALUES (:orden, :anterior, :nueva, :ruta, :version, :actor, :cuando)
                        """)
                .param("orden", ordenId)
                .param("anterior", cuadrillaAnteriorId)
                .param("nueva", cuadrillaNuevaId)
                .param("ruta", rutaNuevaId)
                .param("version", versionAnterior)
                .param("actor", actorId)
                .param("cuando", ts(cuando), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public Optional<Reasignacion> ultimaSalidaDe(long ordenId, long cuadrillaId) {
        return jdbc.sql("""
                        SELECT reasignada_en, version_orden_anterior FROM reasignacion
                        WHERE orden_id = :o AND cuadrilla_anterior_id = :c
                        ORDER BY reasignada_en DESC LIMIT 1
                        """)
                .param("o", ordenId).param("c", cuadrillaId)
                .query((rs, n) -> new Reasignacion(instante(rs, "reasignada_en"), rs.getInt("version_orden_anterior")))
                .optional();
    }

    @Override
    public void quitarSuspension(long ordenId) {
        jdbc.sql("UPDATE orden SET motivo_suspension = NULL WHERE id = :id").param("id", ordenId).update();
    }
}
