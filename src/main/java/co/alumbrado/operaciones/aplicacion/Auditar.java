package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.AuditoriaRepositorio.Pendiente;
import co.alumbrado.operaciones.aplicacion.AuditoriaRepositorio.VisitaParaAuditar;
import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.ReglasAuditoria;
import co.alumbrado.operaciones.dominio.ResultadoAuditoria;
import co.alumbrado.operaciones.dominio.Rol;
import co.alumbrado.operaciones.dominio.TipoFoto;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Query 8 y Actions 15 y 16 (JS 5.1 y 5.2): la cola del auditor y su dictamen.
 *
 * - Aprobar deja la orden APROBADA y publica CierreAprobado: ms-reportes cierra el reporte.
 * - Rechazar es una compensación semántica (saga 3): la reparación ya ocurrió, pero su efecto se deshace. La orden
 *   vuelve a ASIGNADA con la misma cuadrilla, queda de primera en su siguiente jornada con la observación y se
 *   publica CierreRechazado: ms-reportes devuelve el reporte a PROGRAMADO.
 */
@Service
public class Auditar {

    static final String RETIRO_POR_RECHAZO = "RECHAZADA_POR_AUDITOR";

    private final AuditoriaRepositorio auditoria;
    private final OperacionRepositorio operaciones;
    private final AlmacenEvidencias almacen;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public Auditar(AuditoriaRepositorio auditoria, OperacionRepositorio operaciones, AlmacenEvidencias almacen,
                   RegistroEventos eventos, Clock reloj) {
        this.auditoria = auditoria;
        this.operaciones = operaciones;
        this.almacen = almacen;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record FotoParaRevisar(TipoFoto tipo, String urlLectura) {
    }

    public record VisitaPendiente(long visitaId, long ordenId, String posteCodigo, Instant ocurridaEn,
                                  List<String> alertas, List<FotoParaRevisar> fotos) {
    }

    public record Dictamen(long visitaId, ResultadoAuditoria dictamen, String observacion, EstadoOrden estadoOrden) {
    }

    @Transactional(readOnly = true)
    public List<VisitaPendiente> pendientes(Identidad identidad) {
        identidad.exigirRol(Rol.AUDITOR, Rol.SUPERVISOR);
        return auditoria.pendientes().stream().map(this::conFotos).toList();
    }

    @Transactional
    public Dictamen aprobar(long visitaId, Identidad identidad) {
        return dictaminar(visitaId, ResultadoAuditoria.APROBADA, null, identidad);
    }

    @Transactional
    public Dictamen rechazar(long visitaId, String observacion, Identidad identidad) {
        return dictaminar(visitaId, ResultadoAuditoria.RECHAZADA, observacion, identidad);
    }

    private Dictamen dictaminar(long visitaId, ResultadoAuditoria resultado, String observacion, Identidad identidad) {
        identidad.exigirRol(Rol.AUDITOR);
        String nota = ReglasAuditoria.exigirObservacion(resultado, observacion);
        VisitaParaAuditar visita = auditoria.bloquearVisita(visitaId).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("VISITA_DESCONOCIDA", "No existe la visita " + visitaId + "."));
        ReglasAuditoria.exigirQueSePuedaAuditar(visita.estado(), identidad.usuarioId());
        Orden orden = operaciones.bloquearOrden(visita.ordenId()).orElseThrow();
        EstadoOrden nuevo = resultado.estadoResultante();
        orden.estado().exigirTransicion(nuevo);

        Instant ahora = reloj.instant();
        auditoria.registrarDictamen(visitaId, identidad.usuarioId(), resultado, nota);
        int version = operaciones.cambiarEstado(orden.id(), nuevo, null, orden.version());
        if (resultado == ResultadoAuditoria.RECHAZADA) {
            auditoria.anotarObservacion(orden.id(), nota);
            volverAProgramar(orden);
        }
        operaciones.registrarHistorial(orden.id(), orden.estado(), nuevo,
                resultado == ResultadoAuditoria.APROBADA ? "CIERRE_APROBADO" : "CIERRE_RECHAZADO: " + nota,
                identidad, ahora);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orden_id", orden.id());
        payload.put("reporte_id", orden.reporteId());
        payload.put("visita_id", visitaId);
        payload.put("auditor_id", identidad.usuarioId());
        if (resultado == ResultadoAuditoria.APROBADA) {
            eventos.registrar("CierreAprobado", orden.id(), version, ahora, identidad, payload);
        } else {
            payload.put("observacion", nota);
            eventos.registrar("CierreRechazado", orden.id(), version, ahora, identidad, payload);
        }
        return new Dictamen(visitaId, resultado, nota, nuevo);
    }

    /**
     * La orden rechazada sale de la ruta donde estaba y queda de primera en la siguiente jornada de la misma
     * cuadrilla: hoy, si todavía no la inició; si no, mañana.
     */
    private void volverAProgramar(Orden orden) {
        for (long rutaId : operaciones.retirarParadas(orden.id(), RETIRO_POR_RECHAZO)) {
            operaciones.compactarPosiciones(rutaId);
        }
        LocalDate hoy = LocalDate.now(reloj.withZone(Fechas.ZONA));
        LocalDate fecha = operaciones.jornada(orden.cuadrillaId(), hoy).iniciada() ? hoy.plusDays(1) : hoy;
        auditoria.ponerDePrimera(operaciones.rutaDe(orden.cuadrillaId(), fecha), orden.id());
    }

    private VisitaPendiente conFotos(Pendiente p) {
        List<FotoParaRevisar> fotos = auditoria.fotos(p.visitaId()).stream()
                .map(f -> new FotoParaRevisar(f.tipo(), almacen.firmarLectura(f.clave())))
                .toList();
        return new VisitaPendiente(p.visitaId(), p.ordenId(), p.posteCodigo(), p.ocurridaEn(), p.alertas(), fotos);
    }
}
