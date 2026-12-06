package co.alumbrado.operaciones.aplicacion;

import java.time.Instant;
import java.util.Map;

/**
 * Guarda un evento en la tabla outbox, en la misma transacción que el cambio (ADR-0009). El publicador lo pasa
 * después al stream eventos.reportes.
 */
public interface RegistroEventos {

    void registrar(String tipo, long entidadId, int versionEntidad, Instant ocurridoEn, Identidad actor,
                   Map<String, Object> payload);
}
