package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.Asignable;
import co.alumbrado.operaciones.dominio.CuadrillaCandidata;
import co.alumbrado.operaciones.dominio.OrdenadorParadas;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Query 6: sugerir una ruta para una zona (JS 4.2). Toma los principales asignables de la zona, sugiere la
 * cuadrilla con la base más cercana y ordena las paradas desde esa base, empezando por la mayor prioridad.
 * Hoy arma un solo grupo por zona; agrupar en varias rutas por cercanía queda para después.
 */
@Service
public class SugerirRuta {

    private final ProyeccionReportes proyeccion;
    private final CuadrillaRepositorio cuadrillas;
    private final Clock reloj;

    public SugerirRuta(ProyeccionReportes proyeccion, CuadrillaRepositorio cuadrillas, Clock reloj) {
        this.proyeccion = proyeccion;
        this.cuadrillas = cuadrillas;
        this.reloj = reloj;
    }

    public record Sugerencia(Optional<CuadrillaCandidata> cuadrilla, List<Asignable> paradas) {
    }

    @Transactional(readOnly = true)
    public Sugerencia ejecutar(int zonaId, LocalDate fecha, Identidad identidad) {
        identidad.exigirRol(Rol.SUPERVISOR);
        LocalDate dia = fecha != null ? fecha : LocalDate.now(reloj.withZone(Fechas.ZONA));
        List<Asignable> asignables = proyeccion.asignablesDeZona(zonaId);
        if (asignables.isEmpty()) {
            return new Sugerencia(Optional.empty(), List.of());
        }
        List<Punto> postes = asignables.stream().map(Asignable::poste).toList();
        Optional<CuadrillaCandidata> cuadrilla = CuadrillaCandidata.masCercana(cuadrillas.conMiembrosEn(dia), postes);
        Punto partida = cuadrilla.map(CuadrillaCandidata::base).orElse(Punto.centro(postes));
        return new Sugerencia(cuadrilla, OrdenadorParadas.ordenar(asignables, partida));
    }
}
