package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.Rol;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Comprobaciones comunes de las Actions 13 y 14: la orden existe, el técnico la ve en la versión que dice y la orden
 * era de su cuadrilla el día de la visita (ocurrida_en, hora de Colombia), aunque la sincronice después.
 */
@Component
public class OrdenDelTecnico {

    /** Margen para la diferencia de reloj entre el teléfono y el servidor. */
    static final Duration TOLERANCIA_RELOJ = Duration.ofMinutes(5);

    private final OperacionRepositorio operaciones;
    private final CuadrillaRepositorio cuadrillas;
    private final Clock reloj;

    public OrdenDelTecnico(OperacionRepositorio operaciones, CuadrillaRepositorio cuadrillas, Clock reloj) {
        this.operaciones = operaciones;
        this.cuadrillas = cuadrillas;
        this.reloj = reloj;
    }

    /** Devuelve la orden bloqueada hasta el fin de la transacción. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Orden exigir(long ordenId, int versionOrden, Instant ocurridaEn, Identidad identidad) {
        identidad.exigirRol(Rol.TECNICO);
        if (ocurridaEn.isAfter(reloj.instant().plus(TOLERANCIA_RELOJ))) {
            throw ErrorDeNegocio.datosInvalidos("FECHA_FUTURA", "La hora de la visita no puede estar en el futuro.",
                    Fechas.iso(ocurridaEn));
        }
        Orden orden = operaciones.bloquearOrden(ordenId).orElseThrow(() ->
                ErrorDeNegocio.noEncontrado("ORDEN_DESCONOCIDA", "No existe la orden " + ordenId + "."));
        LocalDate diaDeLaVisita = ocurridaEn.atZone(Fechas.ZONA).toLocalDate();
        boolean esDeSuCuadrilla = cuadrillas.cuadrillaDelTecnico(identidad.usuarioId(), diaDeLaVisita)
                .map(c -> c == orden.cuadrillaId())
                .orElse(false);
        if (!esDeSuCuadrilla) {
            throw ErrorDeNegocio.conflicto("ASIGNACION_INCOMPATIBLE",
                    "La orden no estaba asignada a su cuadrilla el día de la visita.", diaDeLaVisita.toString());
        }
        if (orden.version() != versionOrden) {
            throw ErrorDeNegocio.conflicto("CONFLICTO_VERSION",
                    "La orden cambió desde que la descargó. Actualice la jornada y revise la orden.",
                    "version actual " + orden.version());
        }
        return orden;
    }
}
