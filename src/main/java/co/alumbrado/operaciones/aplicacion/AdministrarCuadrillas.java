package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.CuadrillaRepositorio.Cuadrilla;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ReglasMembresia;
import co.alumbrado.operaciones.dominio.ReglasMembresia.Miembro;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Action 19: administrar cuadrillas y su membresía por día (JS 6.1). */
@Service
public class AdministrarCuadrillas {

    private final CuadrillaRepositorio cuadrillas;
    private final Clock reloj;

    public AdministrarCuadrillas(CuadrillaRepositorio cuadrillas, Clock reloj) {
        this.cuadrillas = cuadrillas;
        this.reloj = reloj;
    }

    public record CuadrillaConMiembros(Cuadrilla cuadrilla, LocalDate fecha, List<Miembro> miembros) {
    }

    @Transactional
    public CuadrillaConMiembros crear(String nombre, int zonaId, Punto base, Identidad identidad) {
        identidad.exigirRol(Rol.ADMINISTRADOR);
        String limpio = exigirNombre(nombre);
        if (cuadrillas.existeNombre(limpio, null)) {
            throw ErrorDeNegocio.conflicto("NOMBRE_REPETIDO", "Ya existe una cuadrilla con ese nombre.", limpio);
        }
        long id = cuadrillas.crear(limpio, zonaId, base);
        return conMiembros(buscar(id), hoy());
    }

    @Transactional
    public CuadrillaConMiembros actualizar(long id, String nombre, int zonaId, Punto base, Identidad identidad) {
        identidad.exigirRol(Rol.ADMINISTRADOR);
        buscar(id);
        String limpio = exigirNombre(nombre);
        if (cuadrillas.existeNombre(limpio, id)) {
            throw ErrorDeNegocio.conflicto("NOMBRE_REPETIDO", "Ya existe una cuadrilla con ese nombre.", limpio);
        }
        cuadrillas.actualizar(id, limpio, zonaId, base);
        return conMiembros(buscar(id), hoy());
    }

    /** Un técnico solo pertenece a una cuadrilla por día (glosario). */
    @Transactional
    public CuadrillaConMiembros reemplazarMiembros(long id, LocalDate fecha, List<Miembro> miembros,
                                                   Identidad identidad) {
        identidad.exigirRol(Rol.ADMINISTRADOR);
        Cuadrilla cuadrilla = buscar(id);
        if (fecha == null) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Indique la fecha de la membresía.", "fecha");
        }
        ReglasMembresia.validar(miembros);
        for (Miembro m : miembros) {
            Optional<Long> otra = cuadrillas.cuadrillaDelTecnico(m.usuarioIdp(), fecha);
            if (otra.isPresent() && otra.get() != id) {
                throw ErrorDeNegocio.conflicto("TECNICO_EN_OTRA_CUADRILLA",
                        "El técnico " + m.usuarioIdp() + " ya está en otra cuadrilla ese día.",
                        "cuadrilla_id=" + otra.get());
            }
        }
        cuadrillas.reemplazarMiembros(id, fecha, miembros);
        return conMiembros(cuadrilla, fecha);
    }

    @Transactional(readOnly = true)
    public List<CuadrillaConMiembros> listar(LocalDate fecha, Identidad identidad) {
        identidad.exigirRol(Rol.ADMINISTRADOR, Rol.SUPERVISOR);
        LocalDate dia = fecha != null ? fecha : hoy();
        return cuadrillas.listar().stream().map(c -> conMiembros(c, dia)).toList();
    }

    private CuadrillaConMiembros conMiembros(Cuadrilla c, LocalDate fecha) {
        return new CuadrillaConMiembros(c, fecha, cuadrillas.miembros(c.id(), fecha));
    }

    private Cuadrilla buscar(long id) {
        return cuadrillas.buscar(id).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("CUADRILLA_DESCONOCIDA", "No existe la cuadrilla " + id + "."));
    }

    private static String exigirNombre(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "La cuadrilla necesita un nombre.", "nombre");
        }
        return nombre.trim();
    }

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(Fechas.ZONA));
    }
}
