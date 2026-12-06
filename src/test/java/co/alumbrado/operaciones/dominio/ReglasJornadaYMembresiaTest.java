package co.alumbrado.operaciones.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.alumbrado.operaciones.dominio.ReglasMembresia.Miembro;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReglasJornadaYMembresiaTest {

    private static final Instant INICIO = Instant.parse("2026-12-09T12:05:00Z");

    @Test
    void unaJornadaSoloSeIniciaUnaVez() {
        EstadoJornada.SIN_INICIAR.exigirQueSePuedaIniciar();
        ErrorDeNegocio e = assertThrows(ErrorDeNegocio.class,
                () -> new EstadoJornada(1L, INICIO, null).exigirQueSePuedaIniciar());
        assertEquals("JORNADA_YA_INICIADA", e.codigo());
    }

    @Test
    void soloSeFinalizaUnaJornadaAbierta() {
        new EstadoJornada(1L, INICIO, null).exigirQueSePuedaFinalizar();
        assertEquals("JORNADA_NO_INICIADA", assertThrows(ErrorDeNegocio.class,
                EstadoJornada.SIN_INICIAR::exigirQueSePuedaFinalizar).codigo());
        assertEquals("JORNADA_YA_FINALIZADA", assertThrows(ErrorDeNegocio.class,
                () -> new EstadoJornada(1L, INICIO, INICIO.plusSeconds(3600)).exigirQueSePuedaFinalizar()).codigo());
    }

    @Test
    void laCuadrillaTieneExactamenteUnResponsable() {
        ReglasMembresia.validar(List.of(new Miembro("tec-1", "Luis", true), new Miembro("tec-2", "Ana", false)));
        assertThrows(ErrorDeNegocio.class, () -> ReglasMembresia.validar(
                List.of(new Miembro("tec-1", "Luis", false), new Miembro("tec-2", "Ana", false))));
        assertThrows(ErrorDeNegocio.class, () -> ReglasMembresia.validar(
                List.of(new Miembro("tec-1", "Luis", true), new Miembro("tec-2", "Ana", true))));
    }

    @Test
    void rechazaMembresiasVaciasORepetidas() {
        assertThrows(ErrorDeNegocio.class, () -> ReglasMembresia.validar(List.of()));
        assertThrows(ErrorDeNegocio.class, () -> ReglasMembresia.validar(
                List.of(new Miembro("tec-1", "Luis", true), new Miembro("tec-1", "Luis", false))));
        assertThrows(ErrorDeNegocio.class, () -> ReglasMembresia.validar(List.of(new Miembro(" ", "Luis", true))));
    }
}
