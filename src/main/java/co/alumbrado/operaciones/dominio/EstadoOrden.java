package co.alumbrado.operaciones.dominio;

import java.util.EnumSet;
import java.util.Set;

/** Estado de la orden de trabajo (modelo de dominio). Lo mantiene solo ms-operaciones. */
public enum EstadoOrden {
    ASIGNADA,
    SUSPENDIDA,
    EN_REVISION,
    APROBADA,
    CANCELADA;

    /** Un reporte principal tiene como máximo una orden activa (índice orden_una_activa_por_reporte). */
    public boolean esActiva() {
        return this == ASIGNADA || this == SUSPENDIDA || this == EN_REVISION;
    }

    public boolean puedePasarA(EstadoOrden nuevo) {
        return transiciones().contains(nuevo);
    }

    private Set<EstadoOrden> transiciones() {
        return switch (this) {
            case ASIGNADA -> EnumSet.of(EN_REVISION, SUSPENDIDA, CANCELADA);
            case SUSPENDIDA -> EnumSet.of(ASIGNADA, CANCELADA);
            case EN_REVISION -> EnumSet.of(APROBADA, ASIGNADA, CANCELADA);
            case APROBADA, CANCELADA -> EnumSet.noneOf(EstadoOrden.class);
        };
    }

    public void exigirTransicion(EstadoOrden nuevo) {
        if (!puedePasarA(nuevo)) {
            throw ErrorDeNegocio.conflicto("ESTADO_INCOMPATIBLE",
                    "La orden está " + this + " y no puede pasar a " + nuevo + ".", name());
        }
    }
}
