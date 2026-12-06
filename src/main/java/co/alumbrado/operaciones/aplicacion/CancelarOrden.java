package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.MotivoCancelacion;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cancela una orden y retira su parada de la ruta. La usan el retiro del supervisor (saga 6) y las compensaciones
 * que llegan por eventos: ProgramacionRechazada (C1 de la saga 1) y ReporteAnulado (saga 4). La orden cancelada
 * nunca se borra: queda con su motivo y su historial.
 */
@Component
public class CancelarOrden {

    static final String RETIRO_POR_CANCELACION = "CANCELADA";

    private final OperacionRepositorio operaciones;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public CancelarOrden(OperacionRepositorio operaciones, RegistroEventos eventos, Clock reloj) {
        this.operaciones = operaciones;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Orden cancelar(Orden orden, MotivoCancelacion motivo, Identidad actor) {
        orden.estado().exigirTransicion(EstadoOrden.CANCELADA);
        Instant ahora = reloj.instant();
        int version = operaciones.cambiarEstado(orden.id(), EstadoOrden.CANCELADA, motivo, orden.version());
        for (long rutaId : operaciones.retirarParadas(orden.id(), RETIRO_POR_CANCELACION)) {
            operaciones.compactarPosiciones(rutaId);
        }
        operaciones.registrarHistorial(orden.id(), orden.estado(), EstadoOrden.CANCELADA, motivo.name(), actor, ahora);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orden_id", orden.id());
        payload.put("reporte_id", orden.reporteId());
        payload.put("motivo", motivo.name());
        eventos.registrar("OrdenCancelada", orden.id(), version, ahora, actor, payload);
        return new Orden(orden.id(), orden.reporteId(), orden.cuadrillaId(), EstadoOrden.CANCELADA, version);
    }
}
