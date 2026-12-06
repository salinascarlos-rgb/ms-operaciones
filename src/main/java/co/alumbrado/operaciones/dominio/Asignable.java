package co.alumbrado.operaciones.dominio;

import java.time.Instant;

/** Reporte principal que se puede poner en una ruta (proyección reporte_asignable). */
public record Asignable(long reporteId, String radicado, Prioridad prioridad, Instant venceEn, int cantidadReportes,
                        Punto poste) {
}
