package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.CuadrillaRepositorio.Cuadrilla;
import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.aplicacion.ReasignacionRepositorio.Ruta;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.ReglasReasignacion;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Actions 8 y 10 (JS 4.2): el supervisor mueve una orden.
 *
 * - Reasignar: una orden ASIGNADA pasa a otra cuadrilla; su parada sale de la ruta anterior y queda de última en la
 *   de destino. Publica OrdenReasignada. Si después llega una visita de la cuadrilla anterior hecha antes del
 *   traslado, se acepta (saga 5, ver OrdenDelTecnico).
 * - Reprogramar: una orden SUSPENDIDA vuelve a ASIGNADA en la ruta indicada, que puede ser de otra cuadrilla
 *   (por ejemplo, si el motivo fue REQUIERE_OTRA_CUADRILLA). Publica OrdenReprogramada.
 */
@Service
public class MoverOrden {

    static final String RETIRO_POR_REASIGNACION = "REASIGNADA";
    static final String RETIRO_POR_REPROGRAMACION = "REPROGRAMADA";

    private final OperacionRepositorio operaciones;
    private final CuadrillaRepositorio cuadrillas;
    private final ReasignacionRepositorio reasignaciones;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public MoverOrden(OperacionRepositorio operaciones, CuadrillaRepositorio cuadrillas,
                      ReasignacionRepositorio reasignaciones, RegistroEventos eventos, Clock reloj) {
        this.operaciones = operaciones;
        this.cuadrillas = cuadrillas;
        this.reasignaciones = reasignaciones;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record OrdenMovida(long ordenId, long cuadrillaId, long rutaId, int posicion, EstadoOrden estado) {
    }

    /** Se indica la ruta de destino o la fecha; con la fecha se usa (o se crea) la ruta de esa cuadrilla ese día. */
    @Transactional
    public OrdenMovida reasignar(long ordenId, long cuadrillaDestinoId, Long rutaDestinoId, LocalDate fechaDestino,
                                 Identidad identidad) {
        identidad.exigirRol(Rol.SUPERVISOR);
        if (rutaDestinoId == null && fechaDestino == null) {
            throw ErrorDeNegocio.datosInvalidos("DESTINO_INVALIDO",
                    "Indique la ruta de destino o la fecha de destino.", null);
        }
        Orden orden = bloquear(ordenId);
        ReglasReasignacion.exigirReasignable(orden.estado());
        Cuadrilla destino = cuadrillaActiva(cuadrillaDestinoId);
        if (destino.id() == orden.cuadrillaId()) {
            throw ErrorDeNegocio.datosInvalidos("DESTINO_INVALIDO",
                    "La orden ya es de esa cuadrilla. Para cambiarle el día, retírela y asígnela otra vez.",
                    destino.nombre());
        }
        long rutaId = rutaDestino(destino.id(), rutaDestinoId, fechaDestino);

        Instant ahora = reloj.instant();
        int posicion = moverParada(orden.id(), rutaId, RETIRO_POR_REASIGNACION);
        int version = reasignaciones.cambiarCuadrilla(orden.id(), destino.id(), orden.version());
        reasignaciones.registrar(orden.id(), orden.cuadrillaId(), destino.id(), rutaId, orden.version(),
                identidad.actorId(), ahora);
        operaciones.registrarHistorial(orden.id(), orden.estado(), orden.estado(),
                "REASIGNADA a la cuadrilla " + destino.id(), identidad, ahora);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orden_id", orden.id());
        payload.put("reporte_id", orden.reporteId());
        payload.put("cuadrilla_anterior_id", orden.cuadrillaId());
        payload.put("cuadrilla_nueva_id", destino.id());
        payload.put("ruta_nueva_id", rutaId);
        eventos.registrar("OrdenReasignada", orden.id(), version, ahora, identidad, payload);
        return new OrdenMovida(orden.id(), destino.id(), rutaId, posicion, orden.estado());
    }

    @Transactional
    public OrdenMovida reprogramar(long ordenId, long rutaDestinoId, Identidad identidad) {
        identidad.exigirRol(Rol.SUPERVISOR);
        Orden orden = bloquear(ordenId);
        ReglasReasignacion.exigirReprogramable(orden.estado());
        Ruta ruta = reasignaciones.buscarRuta(rutaDestinoId).orElseThrow(() -> ErrorDeNegocio.datosInvalidos(
                "DESTINO_INVALIDO", "No existe la ruta " + rutaDestinoId + ".", String.valueOf(rutaDestinoId)));
        ReglasReasignacion.exigirFechaVigente(ruta.fecha(), hoy());
        cuadrillaActiva(ruta.cuadrillaId());

        Instant ahora = reloj.instant();
        int posicion = moverParada(orden.id(), ruta.id(), RETIRO_POR_REPROGRAMACION);
        int version = operaciones.cambiarEstado(orden.id(), EstadoOrden.ASIGNADA, null, orden.version());
        reasignaciones.quitarSuspension(orden.id());
        if (ruta.cuadrillaId() != orden.cuadrillaId()) {
            int anterior = version;
            version = reasignaciones.cambiarCuadrilla(orden.id(), ruta.cuadrillaId(), anterior);
            reasignaciones.registrar(orden.id(), orden.cuadrillaId(), ruta.cuadrillaId(), ruta.id(), anterior,
                    identidad.actorId(), ahora);
        }
        operaciones.registrarHistorial(orden.id(), orden.estado(), EstadoOrden.ASIGNADA,
                "REPROGRAMADA en la ruta " + ruta.id(), identidad, ahora);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orden_id", orden.id());
        payload.put("reporte_id", orden.reporteId());
        payload.put("ruta_id", ruta.id());
        payload.put("cuadrilla_id", ruta.cuadrillaId());
        eventos.registrar("OrdenReprogramada", orden.id(), version, ahora, identidad, payload);
        return new OrdenMovida(orden.id(), ruta.cuadrillaId(), ruta.id(), posicion, EstadoOrden.ASIGNADA);
    }

    /** Retira la parada de donde esté y la pone de última en la ruta de destino; devuelve su posición. */
    private int moverParada(long ordenId, long rutaDestinoId, String motivoRetiro) {
        for (long rutaId : operaciones.retirarParadas(ordenId, motivoRetiro)) {
            operaciones.compactarPosiciones(rutaId);
        }
        int posicion = operaciones.ultimaPosicion(rutaDestinoId) + 1;
        operaciones.crearParada(rutaDestinoId, ordenId, posicion);
        return posicion;
    }

    private long rutaDestino(long cuadrillaId, Long rutaDestinoId, LocalDate fechaDestino) {
        if (rutaDestinoId != null) {
            Ruta ruta = reasignaciones.buscarRuta(rutaDestinoId).orElseThrow(() -> ErrorDeNegocio.datosInvalidos(
                    "DESTINO_INVALIDO", "No existe la ruta " + rutaDestinoId + ".", String.valueOf(rutaDestinoId)));
            if (ruta.cuadrillaId() != cuadrillaId || (fechaDestino != null && !fechaDestino.equals(ruta.fecha()))) {
                throw ErrorDeNegocio.datosInvalidos("DESTINO_INVALIDO",
                        "La ruta de destino no es de esa cuadrilla o de esa fecha.", String.valueOf(rutaDestinoId));
            }
            ReglasReasignacion.exigirFechaVigente(ruta.fecha(), hoy());
            return ruta.id();
        }
        ReglasReasignacion.exigirFechaVigente(fechaDestino, hoy());
        return operaciones.rutaDe(cuadrillaId, fechaDestino);
    }

    private Orden bloquear(long ordenId) {
        return operaciones.bloquearOrden(ordenId).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("ORDEN_DESCONOCIDA", "No existe la orden " + ordenId + "."));
    }

    private Cuadrilla cuadrillaActiva(long cuadrillaId) {
        Cuadrilla c = cuadrillas.buscar(cuadrillaId).orElseThrow(() -> ErrorDeNegocio.datosInvalidos(
                "DESTINO_INVALIDO", "No existe la cuadrilla " + cuadrillaId + ".", String.valueOf(cuadrillaId)));
        if (!c.activa()) {
            throw ErrorDeNegocio.conflicto("CUADRILLA_INACTIVA", "La cuadrilla de destino no está activa.", c.nombre());
        }
        return c;
    }

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(Fechas.ZONA));
    }
}
