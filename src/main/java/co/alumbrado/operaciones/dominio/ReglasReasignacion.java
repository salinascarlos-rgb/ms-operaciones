package co.alumbrado.operaciones.dominio;

import java.time.Instant;
import java.time.LocalDate;

/** Reglas para mover una orden entre cuadrillas o reactivarla (Actions 8 y 10, saga 5). */
public final class ReglasReasignacion {

    private ReglasReasignacion() {
    }

    /** Solo se reasigna una orden que la cuadrilla todavía no ha atendido. */
    public static void exigirReasignable(EstadoOrden estado) {
        if (estado != EstadoOrden.ASIGNADA) {
            throw ErrorDeNegocio.conflicto("ESTADO_INCOMPATIBLE",
                    "Solo se reasigna una orden ASIGNADA. Una SUSPENDIDA se reprograma.", estado.name());
        }
    }

    /** Solo se reprograma una orden que quedó suspendida por una visita NO_REPARADA. */
    public static void exigirReprogramable(EstadoOrden estado) {
        if (estado != EstadoOrden.SUSPENDIDA) {
            throw ErrorDeNegocio.conflicto("ESTADO_INCOMPATIBLE",
                    "Solo se reprograma una orden SUSPENDIDA.", estado.name());
        }
    }

    /** La ruta de destino no puede ser de un día que ya pasó. */
    public static void exigirFechaVigente(LocalDate fechaDestino, LocalDate hoy) {
        if (fechaDestino.isBefore(hoy)) {
            throw ErrorDeNegocio.datosInvalidos("DESTINO_INVALIDO",
                    "La ruta de destino es de un día que ya pasó.", fechaDestino.toString());
        }
    }

    /**
     * Saga 5: la visita de la cuadrilla anterior vale si ocurrió antes del traslado (el técnico trabajaba sin
     * señal); si ocurrió después, ya no era su orden.
     */
    public static boolean visitaAnteriorValida(Instant ocurridaEn, Instant reasignadaEn) {
        return ocurridaEn.isBefore(reasignadaEn);
    }
}
