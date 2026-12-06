package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.CuadrillaRepositorio.Cuadrilla;
import co.alumbrado.operaciones.aplicacion.ProyeccionReportes.EstadoAsignable;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 7: asignar una ruta (JS 4.2). Es el paso T1 de la saga 1: valida contra la proyección, crea una orden
 * ASIGNADA por principal y sus paradas, y publica RutaAsignada en la misma transacción (outbox). ms-reportes
 * confirma cada reporte después; si rechaza alguno, llega ProgramacionRechazada y la orden se cancela (C1).
 */
@Service
public class AsignarRuta {

    private final ProyeccionReportes proyeccion;
    private final CuadrillaRepositorio cuadrillas;
    private final OperacionRepositorio operaciones;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public AsignarRuta(ProyeccionReportes proyeccion, CuadrillaRepositorio cuadrillas,
                       OperacionRepositorio operaciones, RegistroEventos eventos, Clock reloj) {
        this.proyeccion = proyeccion;
        this.cuadrillas = cuadrillas;
        this.operaciones = operaciones;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record OrdenCreada(long ordenId, long reporteId, String radicado, int posicion, EstadoOrden estado) {
    }

    public record RutaAsignada(long rutaId, long cuadrillaId, LocalDate fecha, List<OrdenCreada> ordenes) {
    }

    @Transactional
    public RutaAsignada ejecutar(long cuadrillaId, LocalDate fecha, List<String> radicados, Identidad identidad) {
        identidad.exigirRol(Rol.SUPERVISOR);
        Instant ahora = reloj.instant();
        validarEntrada(fecha, radicados, ahora);
        Cuadrilla cuadrilla = cuadrillas.buscar(cuadrillaId).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("CUADRILLA_DESCONOCIDA", "No existe la cuadrilla " + cuadrillaId + "."));
        if (!cuadrilla.activa()) {
            throw ErrorDeNegocio.conflicto("CUADRILLA_INACTIVA", "La cuadrilla no está activa.", cuadrilla.nombre());
        }

        // Primero se validan todos: si uno no sirve, no se crea nada (la ruta es todo o nada).
        List<EstadoAsignable> reportes = new ArrayList<>();
        for (String radicado : radicados) {
            EstadoAsignable r = proyeccion.bloquearPorRadicado(radicado).orElseThrow(() ->
                    ErrorDeNegocio.noEncontrado("RADICADO_DESCONOCIDO",
                            "El radicado " + radicado + " no es un reporte principal conocido."));
            if (!r.asignable()) {
                throw ErrorDeNegocio.conflicto("NO_ASIGNABLE", "El reporte ya no se puede asignar.", radicado);
            }
            if (!r.conLuminaria()) {
                throw ErrorDeNegocio.conflicto("LUMINARIA_PENDIENTE",
                        "El reporte no tiene la luminaria identificada: la cuadrilla no sabría a qué poste ir.",
                        radicado);
            }
            if (r.conOrdenVigente()) {
                throw ErrorDeNegocio.conflicto("ORDEN_ACTIVA", "El reporte ya tiene una orden activa.", radicado);
            }
            reportes.add(r);
        }

        long rutaId = operaciones.rutaDe(cuadrillaId, fecha);
        int posicion = operaciones.ultimaPosicion(rutaId);
        List<OrdenCreada> creadas = new ArrayList<>();
        for (EstadoAsignable r : reportes) {
            long ordenId = operaciones.crearOrden(r.reporteId(), cuadrillaId);
            posicion++;
            operaciones.crearParada(rutaId, ordenId, posicion);
            operaciones.registrarHistorial(ordenId, null, EstadoOrden.ASIGNADA, null, identidad, ahora);
            creadas.add(new OrdenCreada(ordenId, r.reporteId(), r.radicado(), posicion, EstadoOrden.ASIGNADA));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ruta_id", rutaId);
        payload.put("cuadrilla_id", cuadrillaId);
        payload.put("fecha", fecha.toString());
        payload.put("ordenes", creadas.stream().map(o -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orden_id", o.ordenId());
            m.put("reporte_id", o.reporteId());
            m.put("posicion", o.posicion());
            return m;
        }).toList());
        eventos.registrar("RutaAsignada", rutaId, 0, ahora, identidad, payload);
        return new RutaAsignada(rutaId, cuadrillaId, fecha, creadas);
    }

    private static void validarEntrada(LocalDate fecha, List<String> radicados, Instant ahora) {
        if (fecha == null || fecha.isBefore(LocalDate.ofInstant(ahora, Fechas.ZONA))) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "La fecha de la ruta debe ser hoy o posterior.",
                    "fecha");
        }
        if (radicados == null || radicados.isEmpty()) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "La ruta necesita al menos un reporte.",
                    "radicados");
        }
        if (new HashSet<>(radicados).size() != radicados.size()) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Un radicado aparece dos veces.", "radicados");
        }
    }
}
