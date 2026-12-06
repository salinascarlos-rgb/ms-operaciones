package co.alumbrado.operaciones.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class OrdenadorParadasTest {

    private static final Punto BASE = new Punto(3.4400, -76.5250);

    @Test
    void empiezaPorLaMayorPrioridadAunqueEsteLejos() {
        Asignable cercaNormal = asignable("AP-2026-AAAAAA", Prioridad.NORMAL, 3.4401, -76.5250);
        Asignable lejosEmergencia = asignable("AP-2026-BBBBBB", Prioridad.EMERGENCIA, 3.4600, -76.5250);
        Asignable medioAlta = asignable("AP-2026-CCCCCC", Prioridad.ALTA, 3.4450, -76.5250);
        List<Asignable> orden = OrdenadorParadas.ordenar(List.of(cercaNormal, lejosEmergencia, medioAlta), BASE);
        assertEquals(List.of(lejosEmergencia, medioAlta, cercaNormal), orden);
    }

    @Test
    void dentroDeUnaPrioridadVaAlMasCercanoDesdeDondeQuedo() {
        // Tres postes en línea hacia el norte de la base, dados en desorden.
        Asignable a = asignable("AP-2026-AAAAAA", Prioridad.NORMAL, 3.4410, -76.5250);
        Asignable b = asignable("AP-2026-BBBBBB", Prioridad.NORMAL, 3.4420, -76.5250);
        Asignable c = asignable("AP-2026-CCCCCC", Prioridad.NORMAL, 3.4430, -76.5250);
        assertEquals(List.of(a, b, c), OrdenadorParadas.ordenar(List.of(c, a, b), BASE));
    }

    @Test
    void sinCandidatosDevuelveUnaListaVacia() {
        assertTrue(OrdenadorParadas.ordenar(List.of(), BASE).isEmpty());
    }

    @Test
    void laDistanciaEstaEnMetros() {
        double d = new Punto(3.43720, -76.52250).distanciaA(new Punto(3.43735, -76.52250));
        assertTrue(d > 16 && d < 17.5, "distancia: " + d);
    }

    @Test
    void sugiereLaCuadrillaConLaBaseMasCercanaAlGrupo() {
        CuadrillaCandidata norte = new CuadrillaCandidata(1, "Cuadrilla 1", new Punto(3.4600, -76.5250));
        CuadrillaCandidata sur = new CuadrillaCandidata(2, "Cuadrilla 2", new Punto(3.4300, -76.5250));
        List<Punto> grupo = List.of(new Punto(3.4320, -76.5250), new Punto(3.4340, -76.5250));
        assertEquals(sur, CuadrillaCandidata.masCercana(List.of(norte, sur), grupo).orElseThrow());
        assertTrue(CuadrillaCandidata.masCercana(List.of(), grupo).isEmpty());
    }

    static Asignable asignable(String radicado, Prioridad prioridad, double lat, double lon) {
        return new Asignable(radicado.hashCode(), radicado, prioridad, null, 1, new Punto(lat, lon));
    }
}
