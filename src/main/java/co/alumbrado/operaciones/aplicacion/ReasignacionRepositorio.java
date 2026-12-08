package co.alumbrado.operaciones.aplicacion;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/** Rutas por id, cambio de cuadrilla de una orden y su historial de reasignaciones (tabla reasignacion). */
public interface ReasignacionRepositorio {

    Optional<Ruta> buscarRuta(long rutaId);

    /** Cambia la cuadrilla si la versión no cambió; devuelve la nueva versión. */
    int cambiarCuadrilla(long ordenId, long cuadrillaId, int versionEsperada);

    void registrar(long ordenId, long cuadrillaAnteriorId, long cuadrillaNuevaId, long rutaNuevaId,
                   int versionAnterior, String actorId, Instant cuando);

    /** La última vez que la orden salió de esa cuadrilla, si salió alguna vez. */
    Optional<Reasignacion> ultimaSalidaDe(long ordenId, long cuadrillaId);

    void quitarSuspension(long ordenId);

    record Ruta(long id, long cuadrillaId, LocalDate fecha) {
    }

    record Reasignacion(Instant reasignadaEn, int versionAnterior) {
    }
}
