package co.alumbrado.operaciones.dominio;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reglas de la membresía de una cuadrilla en una fecha (glosario: miembro de cuadrilla). */
public final class ReglasMembresia {

    private ReglasMembresia() {
    }

    public record Miembro(String usuarioIdp, String nombre, boolean esResponsable) {
    }

    /** Al menos un miembro, sin repetidos y exactamente un responsable. */
    public static void validar(List<Miembro> miembros) {
        if (miembros == null || miembros.isEmpty()) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "La cuadrilla necesita al menos un técnico.",
                    "miembros");
        }
        Set<String> vistos = new HashSet<>();
        for (Miembro m : miembros) {
            if (m.usuarioIdp() == null || m.usuarioIdp().isBlank() || m.nombre() == null || m.nombre().isBlank()) {
                throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                        "Cada miembro necesita usuario_idp y nombre.", "miembros");
            }
            if (!vistos.add(m.usuarioIdp())) {
                throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                        "Un técnico aparece dos veces.", m.usuarioIdp());
            }
        }
        long responsables = miembros.stream().filter(Miembro::esResponsable).count();
        if (responsables != 1) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "La cuadrilla debe tener exactamente un responsable.", "es_responsable");
        }
    }
}
