package co.alumbrado.operaciones.dominio;

/** Por qué terminó una orden sin reparación (evento OrdenCancelada). */
public enum MotivoCancelacion {
    /** El reporte se anuló en ms-reportes (saga 4). */
    ANULACION,
    /** El supervisor retiró la orden de la ruta (saga 6). */
    RETIRADA_POR_SUPERVISOR,
    /** ms-reportes no pudo programar el reporte (compensación C1 de la saga 1). */
    PROGRAMACION_RECHAZADA,
    /** La reparación llegó para un reporte ya anulado (saga 2). */
    REPARACION_NO_APLICADA
}
