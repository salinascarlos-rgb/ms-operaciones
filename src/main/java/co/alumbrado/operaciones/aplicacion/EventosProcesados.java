package co.alumbrado.operaciones.aplicacion;

import java.util.UUID;

/** Eventos ya aplicados (tabla evento_procesado): un evento repetido no tiene efecto (ADR-0009). */
public interface EventosProcesados {

    /** @return false si el evento ya se había procesado */
    boolean marcar(UUID eventId);
}
