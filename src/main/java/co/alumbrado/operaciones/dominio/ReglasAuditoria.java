package co.alumbrado.operaciones.dominio;

/**
 * Reglas del dictamen del auditor (Actions 15 y 16, JS 5.1 y 5.2). Una visita se audita una sola vez, solo si fue
 * REPARADA, si ms-reportes ya confirmó el paso a REPARADO (ReporteReparado) y si no quedó sin efecto.
 */
public final class ReglasAuditoria {

    public static final int OBSERVACION_MAXIMA = 500;

    private ReglasAuditoria() {
    }

    /** Estado de la visita que importa para auditarla. */
    public record EstadoVisita(ResultadoVisita resultado, boolean listaParaAuditoria, boolean sinEfecto,
                               boolean tieneDictamen, String tecnicoUsuarioIdp) {
    }

    public static void exigirQueSePuedaAuditar(EstadoVisita v, String auditorId) {
        if (v.tieneDictamen()) {
            throw ErrorDeNegocio.conflicto("VISITA_YA_AUDITADA", "La visita ya tiene un dictamen.", null);
        }
        if (v.resultado() != ResultadoVisita.REPARADA || !v.listaParaAuditoria() || v.sinEfecto()) {
            throw ErrorDeNegocio.conflicto("VISITA_NO_PENDIENTE",
                    "La visita no está pendiente de auditoría.", estado(v));
        }
        // Quien hizo el trabajo no puede aprobarlo (separación de funciones).
        if (v.tecnicoUsuarioIdp() != null && v.tecnicoUsuarioIdp().equals(auditorId)) {
            throw ErrorDeNegocio.noAutorizado("VISITA_PROPIA", "No puede auditar una visita que usted registró.");
        }
    }

    /** El rechazo siempre lleva la observación: la cuadrilla la ve en su siguiente jornada. */
    public static String exigirObservacion(ResultadoAuditoria resultado, String observacion) {
        String limpia = observacion == null ? null : observacion.strip();
        if (resultado == ResultadoAuditoria.RECHAZADA && (limpia == null || limpia.isEmpty())) {
            throw ErrorDeNegocio.datosInvalidos("OBSERVACION_OBLIGATORIA",
                    "Para rechazar una visita debe escribir la observación.", null);
        }
        if (limpia != null && limpia.length() > OBSERVACION_MAXIMA) {
            throw ErrorDeNegocio.datosInvalidos("OBSERVACION_MUY_LARGA",
                    "La observación admite hasta " + OBSERVACION_MAXIMA + " caracteres.", null);
        }
        return limpia == null || limpia.isEmpty() ? null : limpia;
    }

    private static String estado(EstadoVisita v) {
        if (v.sinEfecto()) {
            return "SIN_EFECTO";
        }
        if (v.resultado() != ResultadoVisita.REPARADA) {
            return v.resultado().name();
        }
        return "ESPERANDO_REPORTE_REPARADO";
    }
}
