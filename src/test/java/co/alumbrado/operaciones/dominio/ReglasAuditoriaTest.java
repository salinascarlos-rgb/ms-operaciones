package co.alumbrado.operaciones.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.alumbrado.operaciones.dominio.ReglasAuditoria.EstadoVisita;
import org.junit.jupiter.api.Test;

class ReglasAuditoriaTest {

    private static final EstadoVisita PENDIENTE = new EstadoVisita(ResultadoVisita.REPARADA, true, false, false, "tec-1");

    @Test
    void soloSeAuditaUnaVisitaReparadaHabilitadaYSinDictamen() {
        ReglasAuditoria.exigirQueSePuedaAuditar(PENDIENTE, "aud-1");
        assertEquals("VISITA_YA_AUDITADA", codigo(new EstadoVisita(ResultadoVisita.REPARADA, true, false, true, "tec-1")));
        // Todavía no llegó ReporteReparado de ms-reportes.
        assertEquals("VISITA_NO_PENDIENTE", codigo(new EstadoVisita(ResultadoVisita.REPARADA, false, false, false, "tec-1")));
        // Llegó ReparacionNoAplicada: el reporte estaba anulado.
        assertEquals("VISITA_NO_PENDIENTE", codigo(new EstadoVisita(ResultadoVisita.REPARADA, true, true, false, "tec-1")));
        assertEquals("VISITA_NO_PENDIENTE", codigo(new EstadoVisita(ResultadoVisita.NO_REPARADA, true, false, false, "tec-1")));
    }

    @Test
    void elAuditorNoPuedeSerQuienRegistroLaVisita() {
        ErrorDeNegocio e = assertThrows(ErrorDeNegocio.class,
                () -> ReglasAuditoria.exigirQueSePuedaAuditar(PENDIENTE, "tec-1"));
        assertEquals("VISITA_PROPIA", e.codigo());
        assertEquals(ErrorDeNegocio.Tipo.NO_AUTORIZADO, e.tipo());
    }

    @Test
    void elRechazoExigeObservacionYLaAprobacionNo() {
        assertEquals(null, ReglasAuditoria.exigirObservacion(ResultadoAuditoria.APROBADA, null));
        assertEquals("Falta la foto encendida", ReglasAuditoria.exigirObservacion(ResultadoAuditoria.RECHAZADA,
                "  Falta la foto encendida "));
        assertEquals("OBSERVACION_OBLIGATORIA", assertThrows(ErrorDeNegocio.class,
                () -> ReglasAuditoria.exigirObservacion(ResultadoAuditoria.RECHAZADA, "   ")).codigo());
        assertEquals("OBSERVACION_MUY_LARGA", assertThrows(ErrorDeNegocio.class,
                () -> ReglasAuditoria.exigirObservacion(ResultadoAuditoria.RECHAZADA, "x".repeat(501))).codigo());
    }

    @Test
    void aprobarCierraLaOrdenYRechazarLaDevuelveALaCuadrilla() {
        assertEquals(EstadoOrden.APROBADA, ResultadoAuditoria.APROBADA.estadoResultante());
        assertEquals(EstadoOrden.ASIGNADA, ResultadoAuditoria.RECHAZADA.estadoResultante());
        EstadoOrden.EN_REVISION.exigirTransicion(EstadoOrden.APROBADA);
        EstadoOrden.EN_REVISION.exigirTransicion(EstadoOrden.ASIGNADA);
    }

    private static String codigo(EstadoVisita v) {
        return assertThrows(ErrorDeNegocio.class, () -> ReglasAuditoria.exigirQueSePuedaAuditar(v, "aud-1")).codigo();
    }
}
