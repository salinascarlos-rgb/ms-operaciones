package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.MotivoCancelacion;
import co.alumbrado.operaciones.dominio.Rol;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 9: el supervisor retira una orden de la ruta (saga 6, compensación manual de la asignación). La orden
 * queda CANCELADA por RETIRADA_POR_SUPERVISOR; al recibir OrdenCancelada, ms-reportes devuelve el reporte a RECIBIDO.
 */
@Service
public class RetirarOrden {

    private final OperacionRepositorio operaciones;
    private final CancelarOrden cancelarOrden;

    public RetirarOrden(OperacionRepositorio operaciones, CancelarOrden cancelarOrden) {
        this.operaciones = operaciones;
        this.cancelarOrden = cancelarOrden;
    }

    @Transactional
    public Orden ejecutar(long ordenId, Identidad identidad) {
        identidad.exigirRol(Rol.SUPERVISOR);
        Orden orden = operaciones.bloquearOrden(ordenId).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("ORDEN_DESCONOCIDA", "No existe la orden " + ordenId + "."));
        // Una orden en revisión ya tiene una reparación registrada: retirarla no tiene sentido.
        if (orden.estado() != EstadoOrden.ASIGNADA && orden.estado() != EstadoOrden.SUSPENDIDA) {
            throw ErrorDeNegocio.conflicto("ESTADO_INCOMPATIBLE",
                    "Solo se retira una orden ASIGNADA o SUSPENDIDA.", orden.estado().name());
        }
        return cancelarOrden.cancelar(orden, MotivoCancelacion.RETIRADA_POR_SUPERVISOR, identidad);
    }
}
