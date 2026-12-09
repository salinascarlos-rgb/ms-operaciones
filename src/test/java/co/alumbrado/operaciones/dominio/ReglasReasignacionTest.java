package co.alumbrado.operaciones.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ReglasReasignacionTest {

    private static final Instant REASIGNADA = Instant.parse("2026-12-09T15:00:00Z");

    @Test
    void seReasignaUnaOrdenAsignadaYSeReprogramaUnaSuspendida() {
        ReglasReasignacion.exigirReasignable(EstadoOrden.ASIGNADA);
        ReglasReasignacion.exigirReprogramable(EstadoOrden.SUSPENDIDA);
        assertEquals("ESTADO_INCOMPATIBLE", assertThrows(ErrorDeNegocio.class,
                () -> ReglasReasignacion.exigirReasignable(EstadoOrden.EN_REVISION)).codigo());
        assertEquals("ESTADO_INCOMPATIBLE", assertThrows(ErrorDeNegocio.class,
                () -> ReglasReasignacion.exigirReasignable(EstadoOrden.SUSPENDIDA)).codigo());
        assertEquals("ESTADO_INCOMPATIBLE", assertThrows(ErrorDeNegocio.class,
                () -> ReglasReasignacion.exigirReprogramable(EstadoOrden.ASIGNADA)).codigo());
    }

    @Test
    void laRutaDeDestinoNoPuedeSerDeUnDiaPasado() {
        LocalDate hoy = LocalDate.of(2026, 12, 9);
        ReglasReasignacion.exigirFechaVigente(hoy, hoy);
        ReglasReasignacion.exigirFechaVigente(hoy.plusDays(1), hoy);
        assertEquals("DESTINO_INVALIDO", assertThrows(ErrorDeNegocio.class,
                () -> ReglasReasignacion.exigirFechaVigente(hoy.minusDays(1), hoy)).codigo());
    }

    @Test
    void laVisitaDeLaCuadrillaAnteriorValeSoloSiOcurrioAntesDelTraslado() {
        assertTrue(ReglasReasignacion.visitaAnteriorValida(REASIGNADA.minusSeconds(600), REASIGNADA));
        assertFalse(ReglasReasignacion.visitaAnteriorValida(REASIGNADA.plusSeconds(60), REASIGNADA));
        assertFalse(ReglasReasignacion.visitaAnteriorValida(REASIGNADA, REASIGNADA));
    }
}
