package co.alumbrado.operaciones.dominio;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Cuadrilla que se puede sugerir para un grupo de paradas. */
public record CuadrillaCandidata(long id, String nombre, Punto base) {

    /** La cuadrilla sugerida es la que tiene su base más cerca del grupo de reportes (regla 3). */
    public static Optional<CuadrillaCandidata> masCercana(List<CuadrillaCandidata> cuadrillas, List<Punto> grupo) {
        if (cuadrillas.isEmpty() || grupo.isEmpty()) {
            return Optional.empty();
        }
        Punto centro = Punto.centro(grupo);
        return cuadrillas.stream()
                .min(Comparator.<CuadrillaCandidata>comparingDouble(c -> c.base().distanciaA(centro))
                        .thenComparing(CuadrillaCandidata::nombre));
    }
}
