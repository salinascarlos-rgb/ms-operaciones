package co.alumbrado.operaciones.dominio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Reglas de la visita del técnico (Actions 13 y 14, JS 3.2): qué fotos exige cada resultado, cómo se nombran los
 * objetos en S3 y cuándo se marca una alerta para el auditor.
 */
public final class ReglasVisita {

    /** Distancia máxima entre la foto y el poste antes de marcar alerta para el auditor. */
    public static final double DISTANCIA_MAXIMA_M = 50;
    public static final String ALERTA_DISTANCIA = "DISTANCIA_MAYOR_50M";

    static final String PREFIJO_PENDIENTE = "pendientes/";
    static final String PREFIJO_DEFINITIVO = "evidencias/";
    private static final Pattern SHA256 = Pattern.compile("^[a-fA-F0-9]{64}$");

    private ReglasVisita() {
    }

    /** Foto de la evidencia con su ubicación (puede faltar si el teléfono no tenía GPS). */
    public record Foto(TipoFoto tipo, Punto ubicacion) {
    }

    /** REPARADA exige las fotos INTERVENIDA y ENCENDIDA y no lleva motivo; NO_REPARADA exige el motivo. */
    public static void validar(ResultadoVisita resultado, MotivoNoReparacion motivo, Collection<TipoFoto> tipos) {
        if (resultado == ResultadoVisita.NO_REPARADA) {
            if (motivo == null) {
                throw ErrorDeNegocio.datosInvalidos("MOTIVO_OBLIGATORIO",
                        "Una visita NO_REPARADA debe indicar el motivo.", null);
            }
            return;
        }
        if (motivo != null) {
            throw ErrorDeNegocio.datosInvalidos("MOTIVO_NO_APLICA",
                    "Una visita REPARADA no lleva motivo de no reparación.", motivo.name());
        }
        if (!tipos.contains(TipoFoto.INTERVENIDA) || !tipos.contains(TipoFoto.ENCENDIDA)) {
            throw ErrorDeNegocio.datosInvalidos("FOTOS_OBLIGATORIAS",
                    "Una visita REPARADA exige la foto de la luminaria intervenida y la de la luminaria encendida.",
                    "INTERVENIDA, ENCENDIDA");
        }
    }

    /** Alertas para el auditor: alguna foto tomada a más de 50 m del poste. Sin poste o sin GPS no se marca nada. */
    public static List<String> alertas(Punto poste, Collection<Foto> fotos) {
        List<String> alertas = new ArrayList<>();
        if (poste != null && fotos.stream().anyMatch(f -> f.ubicacion() != null
                && f.ubicacion().distanciaA(poste) > DISTANCIA_MAXIMA_M)) {
            alertas.add(ALERTA_DISTANCIA);
        }
        return alertas;
    }

    /**
     * Clave estable en S3 mientras la visita no se confirma: pendientes/{id_operacion}/{tipo}-{sha256}.jpg. Si la
     * app reintenta con la misma foto, recibe la misma clave y no deja copias sueltas.
     */
    public static String clavePendiente(UUID idOperacion, TipoFoto tipo, String sha256) {
        if (sha256 == null || !SHA256.matcher(sha256).matches()) {
            throw ErrorDeNegocio.datosInvalidos("SHA256_INVALIDO", "El hash SHA-256 de la foto no es válido.", sha256);
        }
        return PREFIJO_PENDIENTE + idOperacion + "/" + tipo.name().toLowerCase(Locale.ROOT) + "-"
                + sha256.toLowerCase(Locale.ROOT) + ".jpg";
    }

    /** La clave de una foto de la visita debe ser la que se firmó para esa operación, tipo y hash. */
    public static void exigirClave(String clave, UUID idOperacion, TipoFoto tipo, String sha256) {
        if (!clavePendiente(idOperacion, tipo, sha256).equals(clave)) {
            throw ErrorDeNegocio.datosInvalidos("CLAVE_INVALIDA",
                    "La clave de la foto no corresponde a la operación, al tipo o al hash enviados.", clave);
        }
    }

    /** Al confirmar la visita la foto se copia de pendientes/ a evidencias/, que se conserva dos años. */
    public static String claveDefinitiva(String clavePendiente) {
        if (!clavePendiente.startsWith(PREFIJO_PENDIENTE)) {
            throw new IllegalArgumentException("No es una clave pendiente: " + clavePendiente);
        }
        return PREFIJO_DEFINITIVO + clavePendiente.substring(PREFIJO_PENDIENTE.length());
    }
}
