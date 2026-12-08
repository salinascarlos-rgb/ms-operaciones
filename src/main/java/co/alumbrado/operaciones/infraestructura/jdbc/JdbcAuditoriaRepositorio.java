package co.alumbrado.operaciones.infraestructura.jdbc;

import static co.alumbrado.operaciones.infraestructura.jdbc.Sql.instante;

import co.alumbrado.operaciones.aplicacion.AuditoriaRepositorio;
import co.alumbrado.operaciones.dominio.ReglasAuditoria.EstadoVisita;
import co.alumbrado.operaciones.dominio.ResultadoAuditoria;
import co.alumbrado.operaciones.dominio.ResultadoVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tablas visita, evidencia y auditoria, y el reordenamiento de la ruta cuando el auditor rechaza. */
@Repository
public class JdbcAuditoriaRepositorio implements AuditoriaRepositorio {

    private final JdbcClient jdbc;

    public JdbcAuditoriaRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<VisitaParaAuditar> bloquearVisita(long visitaId) {
        return jdbc.sql("""
                        SELECT v.id, v.orden_id, v.resultado, v.lista_para_auditoria, v.sin_efecto, t.usuario_idp,
                               EXISTS (SELECT 1 FROM auditoria a WHERE a.visita_id = v.id) AS tiene_dictamen
                        FROM visita v JOIN tecnico t ON t.id = v.tecnico_id
                        WHERE v.id = :id
                        FOR UPDATE OF v
                        """)
                .param("id", visitaId)
                .query((rs, n) -> new VisitaParaAuditar(rs.getLong("id"), rs.getLong("orden_id"), new EstadoVisita(
                        ResultadoVisita.valueOf(rs.getString("resultado")), rs.getBoolean("lista_para_auditoria"),
                        rs.getBoolean("sin_efecto"), rs.getBoolean("tiene_dictamen"), rs.getString("usuario_idp"))))
                .optional();
    }

    @Override
    public void habilitar(long visitaId) {
        jdbc.sql("UPDATE visita SET lista_para_auditoria = true WHERE id = :id AND NOT sin_efecto")
                .param("id", visitaId).update();
    }

    @Override
    public void dejarSinEfecto(long visitaId) {
        jdbc.sql("UPDATE visita SET sin_efecto = true, lista_para_auditoria = false WHERE id = :id")
                .param("id", visitaId).update();
    }

    @Override
    public void registrarDictamen(long visitaId, String auditorId, ResultadoAuditoria resultado, String observacion) {
        jdbc.sql("""
                        INSERT INTO auditoria (visita_id, auditor_id, resultado, observacion)
                        VALUES (:visita, :auditor, :resultado, :observacion)
                        """)
                .param("visita", visitaId)
                .param("auditor", auditorId)
                .param("resultado", resultado.name())
                .param("observacion", observacion, Types.VARCHAR)
                .update();
    }

    @Override
    public List<Pendiente> pendientes() {
        return jdbc.sql("""
                        SELECT v.id, v.orden_id, v.ocurrida_en, v.alertas, ra.poste_codigo, ra.alerta
                        FROM visita v
                        JOIN orden o ON o.id = v.orden_id
                        JOIN reporte_asignable ra ON ra.reporte_id = o.reporte_id
                        WHERE v.resultado = 'REPARADA' AND v.lista_para_auditoria AND NOT v.sin_efecto
                          AND NOT EXISTS (SELECT 1 FROM auditoria a WHERE a.visita_id = v.id)
                        ORDER BY (v.alertas IS NOT NULL OR ra.alerta IS NOT NULL) DESC, v.sincronizada_en, v.id
                        """)
                .query((rs, n) -> new Pendiente(rs.getLong("id"), rs.getLong("orden_id"), rs.getString("poste_codigo"),
                        instante(rs, "ocurrida_en"), alertas(rs.getString("alertas"), rs.getString("alerta"))))
                .list();
    }

    @Override
    public List<FotoGuardada> fotos(long visitaId) {
        return jdbc.sql("SELECT tipo, clave_objeto FROM evidencia WHERE visita_id = :v ORDER BY id")
                .param("v", visitaId)
                .query((rs, n) -> new FotoGuardada(TipoFoto.valueOf(rs.getString("tipo")), rs.getString("clave_objeto")))
                .list();
    }

    @Override
    public void anotarObservacion(long ordenId, String observacion) {
        jdbc.sql("UPDATE orden SET observacion_auditor = :obs WHERE id = :id")
                .param("obs", observacion, Types.VARCHAR).param("id", ordenId).update();
    }

    @Override
    public void ponerDePrimera(long rutaId, long ordenId) {
        jdbc.sql("UPDATE parada SET posicion = posicion + 1 WHERE ruta_id = :r AND vigente")
                .param("r", rutaId).update();
        jdbc.sql("""
                        INSERT INTO parada (ruta_id, orden_id, posicion) VALUES (:r, :o, 1)
                        ON CONFLICT (ruta_id, orden_id)
                        DO UPDATE SET posicion = 1, vigente = true, motivo_retiro = NULL
                        """)
                .param("r", rutaId).param("o", ordenId).update();
    }

    /** Alertas de la visita (distancia) más la del reporte (REPORTE_POSTERIOR), sin repetir. */
    private static List<String> alertas(String deLaVisita, String delReporte) {
        List<String> todas = new ArrayList<>();
        if (deLaVisita != null && !deLaVisita.isBlank()) {
            todas.addAll(List.of(deLaVisita.split(",")));
        }
        if (delReporte != null && !delReporte.isBlank() && !todas.contains(delReporte)) {
            todas.add(delReporte);
        }
        return todas;
    }
}
