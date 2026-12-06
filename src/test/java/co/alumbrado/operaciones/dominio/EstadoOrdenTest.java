package co.alumbrado.operaciones.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EstadoOrdenTest {

    @Test
    void soloAsignadaSuspendidaYEnRevisionSonActivas() {
        assertTrue(EstadoOrden.ASIGNADA.esActiva());
        assertTrue(EstadoOrden.SUSPENDIDA.esActiva());
        assertTrue(EstadoOrden.EN_REVISION.esActiva());
        assertFalse(EstadoOrden.APROBADA.esActiva());
        assertFalse(EstadoOrden.CANCELADA.esActiva());
    }

    @Test
    void lasTransicionesSiguenElModeloDeDominio() {
        assertTrue(EstadoOrden.ASIGNADA.puedePasarA(EstadoOrden.CANCELADA));
        assertTrue(EstadoOrden.SUSPENDIDA.puedePasarA(EstadoOrden.ASIGNADA));
        assertTrue(EstadoOrden.EN_REVISION.puedePasarA(EstadoOrden.ASIGNADA));   // rechazo del auditor
        assertTrue(EstadoOrden.EN_REVISION.puedePasarA(EstadoOrden.CANCELADA));  // compensación de la saga 2
        assertFalse(EstadoOrden.SUSPENDIDA.puedePasarA(EstadoOrden.EN_REVISION));
        assertFalse(EstadoOrden.APROBADA.puedePasarA(EstadoOrden.CANCELADA));
        assertFalse(EstadoOrden.CANCELADA.puedePasarA(EstadoOrden.ASIGNADA));
    }

    @Test
    void unaTransicionInvalidaEsConflicto() {
        ErrorDeNegocio e = assertThrows(ErrorDeNegocio.class,
                () -> EstadoOrden.CANCELADA.exigirTransicion(EstadoOrden.CANCELADA));
        assertEquals(ErrorDeNegocio.Tipo.CONFLICTO, e.tipo());
        assertEquals("ESTADO_INCOMPATIBLE", e.codigo());
    }
}
