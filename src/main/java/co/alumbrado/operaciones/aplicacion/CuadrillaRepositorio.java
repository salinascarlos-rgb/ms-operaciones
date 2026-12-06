package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.CuadrillaCandidata;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ReglasMembresia.Miembro;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Cuadrillas, técnicos y membresía por día. */
public interface CuadrillaRepositorio {

    long crear(String nombre, int zonaId, Punto base);

    void actualizar(long id, String nombre, int zonaId, Punto base);

    boolean existeNombre(String nombre, Long exceptoId);

    Optional<Cuadrilla> buscar(long id);

    List<Cuadrilla> listar();

    List<Miembro> miembros(long cuadrillaId, LocalDate fecha);

    /** Cuadrilla en la que está el técnico esa fecha, si está en alguna. */
    Optional<Long> cuadrillaDelTecnico(String usuarioIdp, LocalDate fecha);

    /** Reemplaza la membresía de la cuadrilla en la fecha; registra los técnicos que no existan. */
    void reemplazarMiembros(long cuadrillaId, LocalDate fecha, List<Miembro> miembros);

    /** Cuadrillas activas con al menos un miembro esa fecha. */
    List<CuadrillaCandidata> conMiembrosEn(LocalDate fecha);

    record Cuadrilla(long id, String nombre, int zonaId, Punto base, boolean activa) {
    }
}
