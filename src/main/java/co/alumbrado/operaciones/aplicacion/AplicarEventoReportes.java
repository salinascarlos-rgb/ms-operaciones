package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.ProyeccionReportes.NuevoPrincipal;
import co.alumbrado.operaciones.dominio.MotivoCancelacion;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aplica un evento del stream eventos.reportes. Cada evento se procesa en una transacción que también guarda su
 * event_id en evento_procesado: si llega dos veces, la segunda no hace nada (ADR-0009).
 *
 * - ReporteRegistrado, LuminariaIdentificada, ReporteVinculado, ReporteDesvinculado y ReportePriorizado mantienen
 *   la proyección reporte_asignable.
 * - ReporteAnulado cancela la orden activa del reporte (saga 4, paso T2).
 * - ProgramacionRechazada cancela la orden que ms-reportes no pudo programar (saga 1, compensación C1).
 * - ReporteReparado habilita la visita en la cola del auditor (saga 2, T3).
 * - ReparacionNoAplicada deja la visita sin efecto y cancela la orden una sola vez (saga 2, compensación).
 */
@Service
public class AplicarEventoReportes {

    private static final Logger log = LoggerFactory.getLogger(AplicarEventoReportes.class);
    public static final String ALERTA_REPORTE_POSTERIOR = "REPORTE_POSTERIOR";

    private final EventosProcesados procesados;
    private final ProyeccionReportes proyeccion;
    private final OperacionRepositorio operaciones;
    private final CancelarOrden cancelarOrden;
    private final AuditoriaRepositorio auditoria;

    public AplicarEventoReportes(EventosProcesados procesados, ProyeccionReportes proyeccion,
                                 OperacionRepositorio operaciones, CancelarOrden cancelarOrden,
                                 AuditoriaRepositorio auditoria) {
        this.procesados = procesados;
        this.proyeccion = proyeccion;
        this.operaciones = operaciones;
        this.cancelarOrden = cancelarOrden;
        this.auditoria = auditoria;
    }

    /** Evento leído del stream: el sobre común del catálogo de eventos. */
    public record EventoEntrante(UUID eventId, String tipo, long entidadId, int versionEntidad, String correlationId,
                                 JsonNode payload) {
    }

    /** @return false si el evento ya se había aplicado */
    @Transactional
    public boolean aplicar(EventoEntrante e) {
        if (!procesados.marcar(e.eventId())) {
            return false;
        }
        Identidad actor = Identidad.sistema(e.correlationId(), e.eventId().toString());
        JsonNode p = e.payload();
        switch (e.tipo()) {
            case "ReporteRegistrado" -> reporteRegistrado(p, e.versionEntidad());
            case "LuminariaIdentificada" -> proyeccion.identificarLuminaria(
                    largo(p, "reporte_id"), texto(p, "poste_codigo"), punto(p.get("poste_ubicacion")));
            case "ReporteVinculado" -> {
                proyeccion.marcarNoAsignable(largo(p, "reporte_id"));
                proyeccion.sumarReportes(largo(p, "principal_id"), 1);
            }
            case "ReporteDesvinculado" -> reporteDesvinculado(p, e.versionEntidad());
            case "ReportePriorizado" -> proyeccion.cambiarPrioridad(
                    largo(p, "reporte_id"), Prioridad.valueOf(texto(p, "prioridad")), instante(p, "vence_en"));
            case "ReporteAnulado" -> {
                long reporteId = largo(p, "reporte_id");
                proyeccion.marcarNoAsignable(reporteId);
                operaciones.bloquearOrdenActivaDe(reporteId)
                        .ifPresent(o -> cancelarOrden.cancelar(o, MotivoCancelacion.ANULACION, actor));
            }
            case "ProgramacionRechazada" -> operaciones.bloquearOrden(largo(p, "orden_id"))
                    .filter(o -> o.estado().esActiva())
                    .ifPresent(o -> cancelarOrden.cancelar(o, MotivoCancelacion.PROGRAMACION_RECHAZADA, actor));
            case "ReporteReparado" -> auditoria.habilitar(largo(p, "visita_id"));
            case "ReparacionNoAplicada" -> {
                auditoria.dejarSinEfecto(largo(p, "visita_id"));
                // Si ReporteAnulado llegó antes, la orden ya está cancelada y no se cancela otra vez.
                operaciones.bloquearOrden(largo(p, "orden_id"))
                        .filter(o -> o.estado().esActiva())
                        .ifPresent(o -> cancelarOrden.cancelar(o, MotivoCancelacion.REPARACION_NO_APLICADA, actor));
            }
            default -> log.debug("Evento {} sin efecto en ms-operaciones", e.tipo());
        }
        return true;
    }

    private void reporteRegistrado(JsonNode p, int version) {
        if ("PRINCIPAL".equals(texto(p, "tipo"))) {
            proyeccion.registrarPrincipal(new NuevoPrincipal(
                    largo(p, "reporte_id"),
                    texto(p, "radicado"),
                    punto(p.get("ubicacion")),
                    texto(p, "poste_codigo"),
                    punto(p.get("poste_ubicacion")),
                    entero(p, "zona_id"),
                    Prioridad.valueOf(texto(p, "prioridad")),
                    instante(p, "vence_en"),
                    version));
            return;
        }
        long principalId = largo(p, "principal_id");
        proyeccion.sumarReportes(principalId, 1);
        // Un reporte nuevo sobre una luminaria cuya reparación espera auditoría: señal de que no funcionó (regla 7).
        if (operaciones.tieneOrdenEnRevision(principalId)) {
            proyeccion.marcarAlerta(principalId, ALERTA_REPORTE_POSTERIOR);
        }
    }

    /**
     * El reporte separado queda como principal en RECIBIDO, con la luminaria pendiente de identificar. El catálogo
     * de eventos todavía no incluye el radicado en ReporteDesvinculado: sin él no se puede listar en las rutas.
     */
    private void reporteDesvinculado(JsonNode p, int version) {
        proyeccion.sumarReportes(largo(p, "principal_anterior_id"), -1);
        String radicado = texto(p, "radicado");
        if (radicado == null) {
            log.warn("ReporteDesvinculado sin radicado (reporte {}): no se agrega a la proyección", largo(p, "reporte_id"));
            return;
        }
        proyeccion.registrarPrincipal(new NuevoPrincipal(largo(p, "reporte_id"), radicado, punto(p.get("ubicacion")),
                null, null, entero(p, "zona_id"), Prioridad.valueOf(texto(p, "prioridad")), instante(p, "vence_en"),
                version));
    }

    // ---------- Lectura del payload ----------

    private static String texto(JsonNode p, String campo) {
        JsonNode v = p.get(campo);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static long largo(JsonNode p, String campo) {
        JsonNode v = p.get(campo);
        if (v == null || v.isNull()) {
            throw new IllegalArgumentException("Falta el campo " + campo + " en el payload");
        }
        return v.asLong();
    }

    private static Integer entero(JsonNode p, String campo) {
        JsonNode v = p.get(campo);
        return v == null || v.isNull() ? null : v.asInt();
    }

    private static Instant instante(JsonNode p, String campo) {
        String v = texto(p, campo);
        return v == null ? null : OffsetDateTime.parse(v).toInstant();
    }

    private static Punto punto(JsonNode nodo) {
        return nodo == null || nodo.isNull() ? null : new Punto(nodo.get("lat").asDouble(), nodo.get("lon").asDouble());
    }
}
