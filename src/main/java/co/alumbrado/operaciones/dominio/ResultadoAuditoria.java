package co.alumbrado.operaciones.dominio;

/** Dictamen del auditor sobre una visita REPARADA (Actions 15 y 16). Hay uno solo por visita. */
public enum ResultadoAuditoria {
    APROBADA,
    RECHAZADA;

    /** Aprobar cierra la orden; rechazarla la devuelve a la misma cuadrilla (saga 3). */
    public EstadoOrden estadoResultante() {
        return this == APROBADA ? EstadoOrden.APROBADA : EstadoOrden.ASIGNADA;
    }
}
