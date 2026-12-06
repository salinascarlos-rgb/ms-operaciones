package co.alumbrado.operaciones.dominio;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Propone el orden de las paradas (modelo de dominio, regla 3): empieza por la mayor prioridad y, dentro de cada
 * prioridad, va al poste más cercano al punto donde está la cuadrilla (vecino más cercano), partiendo de su base.
 * El supervisor puede ajustar el orden antes de confirmar la ruta.
 *
 * No es una optimización de rutas con tráfico (fuera del alcance): es una heurística simple y predecible.
 */
public final class OrdenadorParadas {

    private OrdenadorParadas() {
    }

    public static List<Asignable> ordenar(List<Asignable> candidatos, Punto partida) {
        List<Asignable> resultado = new ArrayList<>(candidatos.size());
        Punto actual = partida;
        for (Prioridad prioridad : Prioridad.values()) {
            List<Asignable> pendientes = new ArrayList<>(candidatos.stream()
                    .filter(a -> a.prioridad() == prioridad)
                    .sorted(Comparator.comparing(Asignable::radicado))   // desempate estable
                    .toList());
            while (!pendientes.isEmpty()) {
                Punto desde = actual;
                Asignable siguiente = pendientes.stream()
                        .min(Comparator.comparingDouble(a -> a.poste().distanciaA(desde)))
                        .orElseThrow();
                resultado.add(siguiente);
                pendientes.remove(siguiente);
                actual = siguiente.poste();
            }
        }
        return resultado;
    }
}
