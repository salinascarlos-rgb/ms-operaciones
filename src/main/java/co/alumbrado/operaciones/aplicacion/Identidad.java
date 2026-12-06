package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.Rol;
import java.util.Arrays;

/**
 * Quién hace el cambio. Si viene de una petición, el BFF puso la identidad en las cabeceras X-Usuario-Id,
 * X-Usuario-Rol y X-Correlation-Id (ADR-0016). Si viene de un evento de otro servicio, el actor es el sistema y
 * causationId es el event_id que lo causó (catálogo de eventos).
 */
public record Identidad(String usuarioId, Rol rol, String correlationId, String causationId) {

    public static final String ACTOR_SISTEMA = "ms-operaciones";
    public static final String ROL_SISTEMA = "SISTEMA";

    public static Identidad anonima(String correlationId) {
        return new Identidad(null, null, correlationId, null);
    }

    /** Cambios que hace el servicio al reaccionar a un evento (compensaciones, proyección). */
    public static Identidad sistema(String correlationId, String causationId) {
        return new Identidad(ACTOR_SISTEMA, null, correlationId, causationId);
    }

    public boolean tieneSesion() {
        return usuarioId != null && rol != null;
    }

    public String actorId() {
        return usuarioId != null ? usuarioId : "anonimo";
    }

    public String actorRol() {
        return rol != null ? rol.name() : ROL_SISTEMA;
    }

    /** El BFF ya revisó el rol; el servicio lo vuelve a revisar porque es quien conoce el recurso (ADR-0014). */
    public void exigirRol(Rol... permitidos) {
        if (!tieneSesion()) {
            throw ErrorDeNegocio.noAutorizado("IDENTIDAD_AUSENTE", "Esta operación necesita un usuario con sesión.");
        }
        if (Arrays.stream(permitidos).noneMatch(r -> r == rol)) {
            throw ErrorDeNegocio.noAutorizado("ROL_NO_AUTORIZADO", "El rol " + rol + " no puede hacer esta operación.");
        }
    }
}
