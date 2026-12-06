package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.Asignable;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Copia local de los reportes principales asignables (tabla reporte_asignable), alimentada por los eventos de
 * ms-reportes. Es una copia eventual: la fuente de verdad es ms-reportes, por eso existe la compensación C1.
 */
public interface ProyeccionReportes {

    /** Agrega un principal nuevo; si ya estaba (evento repetido), no lo cambia. */
    void registrarPrincipal(NuevoPrincipal principal);

    void sumarReportes(long principalId, int cantidad);

    void identificarLuminaria(long reporteId, String posteCodigo, Punto posteUbicacion);

    void cambiarPrioridad(long reporteId, Prioridad prioridad, Instant venceEn);

    void marcarNoAsignable(long reporteId);

    void marcarAlerta(long reporteId, String alerta);

    boolean existe(long reporteId);

    /** Principales de la zona con la luminaria identificada y sin orden activa ni aprobada. */
    List<Asignable> asignablesDeZona(int zonaId);

    /** Busca un principal por radicado y lo bloquea hasta el fin de la transacción (dos supervisores a la vez). */
    Optional<EstadoAsignable> bloquearPorRadicado(String radicado);

    record NuevoPrincipal(long reporteId, String radicado, Punto ubicacion, String posteCodigo, Punto posteUbicacion,
                          Integer zonaId, Prioridad prioridad, Instant venceEn, int version) {
    }

    /**
     * @param asignable        el reporte sigue siendo un principal sin anular, según los eventos de ms-reportes
     * @param conLuminaria     la cuadrilla sabe a qué poste ir
     * @param conOrdenVigente  ya tiene una orden activa o aprobada
     */
    record EstadoAsignable(long reporteId, String radicado, boolean asignable, boolean conLuminaria,
                           boolean conOrdenVigente) {
    }
}
