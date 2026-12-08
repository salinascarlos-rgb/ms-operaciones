package co.alumbrado.operaciones.dominio;

/** Resultado que registra el técnico al visitar una orden (Action 14). */
public enum ResultadoVisita {
    REPARADA,
    NO_REPARADA;

    /** REPARADA deja la orden en revisión del auditor; NO_REPARADA la deja suspendida hasta que el supervisor la reprograme. */
    public EstadoOrden estadoResultante() {
        return this == REPARADA ? EstadoOrden.EN_REVISION : EstadoOrden.SUSPENDIDA;
    }
}
