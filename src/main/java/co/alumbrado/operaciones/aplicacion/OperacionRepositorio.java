package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.EstadoJornada;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.MotivoCancelacion;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Rutas, paradas, órdenes, jornadas e historial en db-operaciones. */
public interface OperacionRepositorio {

    // ---------- Rutas y paradas ----------

    /** Ruta de la cuadrilla en la fecha; la crea si no existe (una por cuadrilla y fecha). */
    long rutaDe(long cuadrillaId, LocalDate fecha);

    Optional<Long> buscarRuta(long cuadrillaId, LocalDate fecha);

    int ultimaPosicion(long rutaId);

    void crearParada(long rutaId, long ordenId, int posicion);

    /** Marca como no vigentes las paradas de la orden; devuelve las rutas afectadas. */
    List<Long> retirarParadas(long ordenId, String motivoRetiro);

    /** Vuelve a numerar 1, 2, 3… las paradas vigentes, conservando el orden. */
    void compactarPosiciones(long rutaId);

    List<ParadaVista> paradasVigentes(long rutaId);

    // ---------- Órdenes ----------

    long crearOrden(long reporteId, long cuadrillaId);

    /** Bloquea la orden hasta el fin de la transacción. */
    Optional<Orden> bloquearOrden(long ordenId);

    Optional<Orden> bloquearOrdenActivaDe(long reporteId);

    boolean tieneOrdenEnRevision(long reporteId);

    /** Cambia el estado si la versión no cambió; devuelve la nueva versión. */
    int cambiarEstado(long ordenId, EstadoOrden nuevo, MotivoCancelacion motivo, int versionEsperada);

    void registrarHistorial(long ordenId, EstadoOrden anterior, EstadoOrden nuevo, String motivo, Identidad actor,
                            Instant ocurridoEn);

    // ---------- Jornadas ----------

    EstadoJornada jornada(long cuadrillaId, LocalDate fecha);

    long iniciarJornada(long cuadrillaId, LocalDate fecha, Instant cuando);

    void finalizarJornada(long jornadaId, Instant cuando);

    record Orden(long id, long reporteId, long cuadrillaId, EstadoOrden estado, int version) {
    }

    record ParadaVista(int posicion, long ordenId, int versionOrden, EstadoOrden estado, long reporteId,
                       String radicado, Punto ubicacion, Prioridad prioridad, String observacionAuditor) {
    }
}
