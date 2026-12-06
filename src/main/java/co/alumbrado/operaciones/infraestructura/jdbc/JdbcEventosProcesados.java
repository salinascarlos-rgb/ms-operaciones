package co.alumbrado.operaciones.infraestructura.jdbc;

import co.alumbrado.operaciones.aplicacion.EventosProcesados;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tabla evento_procesado: se escribe en la misma transacción que el efecto del evento. */
@Repository
public class JdbcEventosProcesados implements EventosProcesados {

    private final JdbcClient jdbc;

    public JdbcEventosProcesados(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean marcar(UUID eventId) {
        return jdbc.sql("INSERT INTO evento_procesado (event_id) VALUES (:id) ON CONFLICT DO NOTHING")
                .param("id", eventId).update() == 1;
    }
}
