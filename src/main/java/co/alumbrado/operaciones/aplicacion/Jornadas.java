package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.ParadaVista;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoJornada;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.ReglasMembresia.Miembro;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Query 7 y Actions 11 y 12: la jornada del técnico (JS 3.1). La cuadrilla sale de la membresía del técnico hoy
 * (hora de Colombia), nunca de lo que mande el cliente: así nadie inicia ni ve la jornada de otra cuadrilla.
 */
@Service
public class Jornadas {

    static final String RETIRO_POR_TRASLADO = "TRASLADADA";

    private final CuadrillaRepositorio cuadrillas;
    private final OperacionRepositorio operaciones;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public Jornadas(CuadrillaRepositorio cuadrillas, OperacionRepositorio operaciones, RegistroEventos eventos,
                    Clock reloj) {
        this.cuadrillas = cuadrillas;
        this.operaciones = operaciones;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record JornadaDelTecnico(long cuadrillaId, LocalDate fecha, long rutaId, EstadoJornada jornada,
                                    List<ParadaVista> paradas) {
    }

    public record Trasladada(long ordenId, long rutaOrigenId, long rutaDestinoId, int posicion) {
    }

    public record ResultadoJornada(long jornadaId, long cuadrillaId, LocalDate fecha, Instant iniciadaEn,
                                   Instant finalizadaEn, List<Trasladada> trasladadas) {
    }

    @Transactional(readOnly = true)
    public JornadaDelTecnico consultar(Identidad identidad) {
        identidad.exigirRol(Rol.TECNICO);
        LocalDate hoy = hoy();
        long cuadrillaId = cuadrillaDeHoy(identidad, hoy);
        long rutaId = operaciones.buscarRuta(cuadrillaId, hoy).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("SIN_RUTA", "Su cuadrilla no tiene ruta asignada hoy."));
        return new JornadaDelTecnico(cuadrillaId, hoy, rutaId, operaciones.jornada(cuadrillaId, hoy),
                operaciones.paradasVigentes(rutaId));
    }

    @Transactional
    public ResultadoJornada iniciar(Identidad identidad) {
        identidad.exigirRol(Rol.TECNICO);
        LocalDate hoy = hoy();
        Instant ahora = reloj.instant();
        long cuadrillaId = cuadrillaDeHoy(identidad, hoy);
        operaciones.jornada(cuadrillaId, hoy).exigirQueSePuedaIniciar();
        long jornadaId = operaciones.iniciarJornada(cuadrillaId, hoy, ahora);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cuadrilla_id", cuadrillaId);
        payload.put("fecha", hoy.toString());
        payload.put("tecnicos_ids", cuadrillas.miembros(cuadrillaId, hoy).stream().map(Miembro::usuarioIdp).toList());
        eventos.registrar("JornadaIniciada", jornadaId, 0, ahora, identidad, payload);
        return new ResultadoJornada(jornadaId, cuadrillaId, hoy, ahora, null, List.of());
    }

    /** Las órdenes ASIGNADAS no atendidas pasan a la ruta del día siguiente; las SUSPENDIDAS las reprograma el supervisor. */
    @Transactional
    public ResultadoJornada finalizar(Identidad identidad) {
        identidad.exigirRol(Rol.TECNICO);
        LocalDate hoy = hoy();
        Instant ahora = reloj.instant();
        long cuadrillaId = cuadrillaDeHoy(identidad, hoy);
        EstadoJornada jornada = operaciones.jornada(cuadrillaId, hoy);
        jornada.exigirQueSePuedaFinalizar();
        operaciones.finalizarJornada(jornada.id(), ahora);

        List<Trasladada> trasladadas = new ArrayList<>();
        Optional<Long> rutaHoy = operaciones.buscarRuta(cuadrillaId, hoy);
        if (rutaHoy.isPresent()) {
            List<ParadaVista> pendientes = operaciones.paradasVigentes(rutaHoy.get()).stream()
                    .filter(p -> p.estado() == EstadoOrden.ASIGNADA)
                    .toList();
            if (!pendientes.isEmpty()) {
                long rutaManana = operaciones.rutaDe(cuadrillaId, hoy.plusDays(1));
                int posicion = operaciones.ultimaPosicion(rutaManana);
                for (ParadaVista p : pendientes) {
                    operaciones.retirarParadas(p.ordenId(), RETIRO_POR_TRASLADO);
                    posicion++;
                    operaciones.crearParada(rutaManana, p.ordenId(), posicion);
                    trasladadas.add(new Trasladada(p.ordenId(), rutaHoy.get(), rutaManana, posicion));
                }
                operaciones.compactarPosiciones(rutaHoy.get());
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cuadrilla_id", cuadrillaId);
        payload.put("fecha", hoy.toString());
        payload.put("ordenes_trasladadas", trasladadas.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orden_id", t.ordenId());
            m.put("ruta_origen_id", t.rutaOrigenId());
            m.put("ruta_destino_id", t.rutaDestinoId());
            m.put("posicion", t.posicion());
            return m;
        }).toList());
        eventos.registrar("JornadaFinalizada", jornada.id(), 1, ahora, identidad, payload);
        return new ResultadoJornada(jornada.id(), cuadrillaId, hoy, jornada.iniciadaEn(), ahora, trasladadas);
    }

    private long cuadrillaDeHoy(Identidad identidad, LocalDate hoy) {
        return cuadrillas.cuadrillaDelTecnico(identidad.usuarioId(), hoy).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("SIN_CUADRILLA_HOY", "No está asignado a ninguna cuadrilla hoy."));
    }

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(Fechas.ZONA));
    }
}
