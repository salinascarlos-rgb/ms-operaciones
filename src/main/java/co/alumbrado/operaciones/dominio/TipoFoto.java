package co.alumbrado.operaciones.dominio;

/** Tipo de foto de la evidencia (Action 13 y 14). */
public enum TipoFoto {
    /** Luminaria intervenida, con el código del poste visible. Obligatoria si la visita fue REPARADA. */
    INTERVENIDA,
    /** Luminaria encendida después de la reparación. Obligatoria si la visita fue REPARADA. */
    ENCENDIDA,
    /** Estado antes de intervenir. Opcional. */
    ANTES
}
