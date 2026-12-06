package co.alumbrado.operaciones.dominio;

import java.time.Instant;

/** Jornada de una cuadrilla en una fecha: empieza al iniciarla en la app y termina al finalizarla (glosario). */
public record EstadoJornada(Long id, Instant iniciadaEn, Instant finalizadaEn) {

    public static final EstadoJornada SIN_INICIAR = new EstadoJornada(null, null, null);

    public boolean iniciada() {
        return iniciadaEn != null;
    }

    public boolean abierta() {
        return iniciadaEn != null && finalizadaEn == null;
    }

    public void exigirQueSePuedaIniciar() {
        if (iniciada()) {
            throw ErrorDeNegocio.conflicto("JORNADA_YA_INICIADA", "La jornada de hoy ya se inició.", null);
        }
    }

    public void exigirQueSePuedaFinalizar() {
        if (!iniciada()) {
            throw ErrorDeNegocio.conflicto("JORNADA_NO_INICIADA", "La jornada de hoy no se ha iniciado.", null);
        }
        if (!abierta()) {
            throw ErrorDeNegocio.conflicto("JORNADA_YA_FINALIZADA", "La jornada de hoy ya se finalizó.", null);
        }
    }
}
