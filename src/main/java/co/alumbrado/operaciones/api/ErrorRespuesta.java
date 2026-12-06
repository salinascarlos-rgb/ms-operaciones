package co.alumbrado.operaciones.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Formato común de error (ADR-0016). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorRespuesta(String codigo, String mensaje, String detalle) {
}
