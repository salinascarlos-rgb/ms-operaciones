package co.alumbrado.operaciones.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.alumbrado.operaciones.dominio.ReglasVisita.Foto;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReglasVisitaTest {

    private static final UUID OPERACION = UUID.fromString("6f1c2a9e-3b7d-4c55-9a10-2e8f4b6d7c01");
    private static final String SHA = "A".repeat(64);
    private static final Punto POSTE = new Punto(3.4372, -76.5225);

    @Test
    void unaVisitaReparadaExigeLasFotosIntervenidaYEncendida() {
        ReglasVisita.validar(ResultadoVisita.REPARADA, null, List.of(TipoFoto.INTERVENIDA, TipoFoto.ENCENDIDA));
        assertEquals("FOTOS_OBLIGATORIAS", assertThrows(ErrorDeNegocio.class, () -> ReglasVisita.validar(
                ResultadoVisita.REPARADA, null, List.of(TipoFoto.INTERVENIDA, TipoFoto.ANTES))).codigo());
        assertEquals("MOTIVO_NO_APLICA", assertThrows(ErrorDeNegocio.class, () -> ReglasVisita.validar(
                ResultadoVisita.REPARADA, MotivoNoReparacion.FALTA_MATERIAL,
                List.of(TipoFoto.INTERVENIDA, TipoFoto.ENCENDIDA))).codigo());
    }

    @Test
    void unaVisitaNoReparadaExigeElMotivoPeroNoFotos() {
        ReglasVisita.validar(ResultadoVisita.NO_REPARADA, MotivoNoReparacion.ACCESO_IMPEDIDO, List.of());
        assertEquals("MOTIVO_OBLIGATORIO", assertThrows(ErrorDeNegocio.class,
                () -> ReglasVisita.validar(ResultadoVisita.NO_REPARADA, null, List.of())).codigo());
    }

    @Test
    void cadaResultadoDejaLaOrdenEnSuEstado() {
        assertEquals(EstadoOrden.EN_REVISION, ResultadoVisita.REPARADA.estadoResultante());
        assertEquals(EstadoOrden.SUSPENDIDA, ResultadoVisita.NO_REPARADA.estadoResultante());
    }

    @Test
    void marcaAlertaSiUnaFotoQuedaAMasDe50MetrosDelPoste() {
        Punto cerca = new Punto(3.43730, -76.5225);   // unos 11 m
        Punto lejos = new Punto(3.43800, -76.5225);   // unos 89 m
        assertTrue(ReglasVisita.alertas(POSTE, List.of(new Foto(TipoFoto.INTERVENIDA, cerca))).isEmpty());
        assertEquals(List.of(ReglasVisita.ALERTA_DISTANCIA), ReglasVisita.alertas(POSTE,
                List.of(new Foto(TipoFoto.INTERVENIDA, cerca), new Foto(TipoFoto.ENCENDIDA, lejos))));
        // Sin GPS o sin poste conocido no hay con qué comparar.
        assertTrue(ReglasVisita.alertas(POSTE, List.of(new Foto(TipoFoto.ENCENDIDA, null))).isEmpty());
        assertTrue(ReglasVisita.alertas(null, List.of(new Foto(TipoFoto.ENCENDIDA, lejos))).isEmpty());
    }

    @Test
    void laClaveEsEstableYPasaDePendientesAEvidencias() {
        String clave = ReglasVisita.clavePendiente(OPERACION, TipoFoto.ENCENDIDA, SHA);
        assertEquals("pendientes/" + OPERACION + "/encendida-" + "a".repeat(64) + ".jpg", clave);
        assertEquals(clave, ReglasVisita.clavePendiente(OPERACION, TipoFoto.ENCENDIDA, SHA.toLowerCase()));
        assertEquals("evidencias/" + OPERACION + "/encendida-" + "a".repeat(64) + ".jpg",
                ReglasVisita.claveDefinitiva(clave));

        ReglasVisita.exigirClave(clave, OPERACION, TipoFoto.ENCENDIDA, SHA);
        assertEquals("CLAVE_INVALIDA", assertThrows(ErrorDeNegocio.class,
                () -> ReglasVisita.exigirClave(clave, UUID.randomUUID(), TipoFoto.ENCENDIDA, SHA)).codigo());
        assertEquals("SHA256_INVALIDO", assertThrows(ErrorDeNegocio.class,
                () -> ReglasVisita.clavePendiente(OPERACION, TipoFoto.ENCENDIDA, "123")).codigo());
    }
}
