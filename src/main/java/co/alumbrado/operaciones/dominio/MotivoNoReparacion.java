package co.alumbrado.operaciones.dominio;

/** Por qué la cuadrilla no pudo reparar (Action 14). Obligatorio si la visita fue NO_REPARADA. */
public enum MotivoNoReparacion {
    FALTA_MATERIAL,
    ACCESO_IMPEDIDO,
    CONDICIONES_INSEGURAS,
    REQUIERE_OTRA_CUADRILLA,
    FALLA_NO_CONSTATADA
}
