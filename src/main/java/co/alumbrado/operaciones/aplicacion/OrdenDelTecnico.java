package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.aplicacion.ReasignacionRepositorio.Reasignacion;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.ReglasReasignacion;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Comprobaciones comunes de las Actions 13 y 14: la orden existe, el técnico la ve en la versión que dice y la orden
 * era de su cuadrilla el día de la visita (ocurrida_en, hora de Colombia), aunque la sincronice después.
 *
 * Saga 5: si la orden se reasignó a otra cuadrilla, la visita de la cuadrilla anterior se acepta solo si ocurrió
 * antes del traslado. En ese caso la versión que se compara es la que la orden tenía al reasignarse.
 */
@Component
public class OrdenDelTecnico {

    /** Margen para la diferencia de reloj entre el teléfono y el servidor. */
    static final Duration TOLERANCIA_RELOJ = Duration.ofMinutes(5);

    private final OperacionRepositorio operaciones;
    private final CuadrillaRepositorio cuadrillas;
    private final ReasignacionRepositorio reasignaciones;
    private final Clock reloj;

    public OrdenDelTecnico(OperacionRepositorio operaciones, CuadrillaRepositorio cuadrillas,
                           ReasignacionRepositorio reasignaciones, Clock reloj) {
        this.operaciones = operaciones;
        this.cuadrillas = cuadrillas;
        this.reasignaciones = reasignaciones;
        this.reloj = reloj;
    }

    /**
     * @param orden              la orden, bloqueada hasta el fin de la transacción
     * @param asignacionAnterior la visita es de la cuadrilla que tenía la orden antes de una reasignación
     */
    public record OrdenVisitada(Orden orden, boolean asignacionAnterior) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OrdenVisitada exigir(long ordenId, int versionOrden, Instant ocurridaEn, Identidad identidad) {
        identidad.exigirRol(Rol.TECNICO);
        if (ocurridaEn.isAfter(reloj.instant().plus(TOLERANCIA_RELOJ))) {
            throw ErrorDeNegocio.datosInvalidos("FECHA_FUTURA", "La hora de la visita no puede estar en el futuro.",
                    Fechas.iso(ocurridaEn));
        }
        Orden orden = operaciones.bloquearOrden(ordenId).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("ORDEN_DESCONOCIDA", "No existe la orden " + ordenId + "."));
        LocalDate diaDeLaVisita = ocurridaEn.atZone(Fechas.ZONA).toLocalDate();
        Long cuadrillaDelTecnico = cuadrillas.cuadrillaDelTecnico(identidad.usuarioId(), diaDeLaVisita).orElse(null);
        if (cuadrillaDelTecnico == null) {
            throw incompatible(diaDeLaVisita);
        }
        if (cuadrillaDelTecnico == orden.cuadrillaId()) {
            exigirVersion(orden.version(), versionOrden);
            return new OrdenVisitada(orden, false);
        }
        Optional<Reasignacion> salida = reasignaciones.ultimaSalidaDe(orden.id(), cuadrillaDelTecnico)
                .filter(r -> ReglasReasignacion.visitaAnteriorValida(ocurridaEn, r.reasignadaEn()));
        if (salida.isEmpty()) {
            throw incompatible(diaDeLaVisita);
        }
        exigirVersion(salida.get().versionAnterior(), versionOrden);
        return new OrdenVisitada(orden, true);
    }

    private static void exigirVersion(int esperada, int recibida) {
        if (esperada != recibida) {
            throw ErrorDeNegocio.conflicto("CONFLICTO_VERSION",
                    "La orden cambió desde que la descargó. Actualice la jornada y revise la orden.",
                    "version actual " + esperada);
        }
    }

    private static ErrorDeNegocio incompatible(LocalDate dia) {
        return ErrorDeNegocio.conflicto("ASIGNACION_INCOMPATIBLE",
                "La orden no estaba asignada a su cuadrilla el día de la visita.", dia.toString());
    }
}
