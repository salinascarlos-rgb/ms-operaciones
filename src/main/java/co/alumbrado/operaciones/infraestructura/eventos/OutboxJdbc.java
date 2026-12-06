package co.alumbrado.operaciones.infraestructura.eventos;

import co.alumbrado.operaciones.aplicacion.Fechas;
import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.aplicacion.RegistroEventos;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Escribe el evento con el sobre común del catálogo de eventos en la tabla outbox. Debe correr dentro de la
 * transacción del cambio (MANDATORY): si no hay transacción, es un error de programación.
 */
@Component
public class OutboxJdbc implements RegistroEventos {

    static final int VERSION_ESQUEMA = 1;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock reloj;

    public OutboxJdbc(JdbcClient jdbc, ObjectMapper json, Clock reloj) {
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(String tipo, long entidadId, int versionEntidad, Instant ocurridoEn, Identidad actor,
                          Map<String, Object> payload) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> sobre = new LinkedHashMap<>();
        sobre.put("event_id", eventId.toString());
        sobre.put("tipo", tipo);
        sobre.put("version_esquema", VERSION_ESQUEMA);
        sobre.put("entidad_id", entidadId);
        sobre.put("version_entidad", versionEntidad);
        sobre.put("ocurrido_en", Fechas.iso(ocurridoEn));
        sobre.put("registrado_en", Fechas.iso(reloj.instant()));
        sobre.put("actor_id", actor.actorId());
        sobre.put("actor_rol", actor.actorRol());
        sobre.put("correlation_id", actor.correlationId() != null ? actor.correlationId() : UUID.randomUUID().toString());
        sobre.put("causation_id", actor.causationId());
        sobre.put("payload", payload);

        jdbc.sql("INSERT INTO outbox (id, tipo, entidad_id, sobre) VALUES (:id, :tipo, :entidad, CAST(:sobre AS jsonb))")
                .param("id", eventId)
                .param("tipo", tipo)
                .param("entidad", entidadId)
                .param("sobre", aJson(sobre))
                .update();
    }

    private String aJson(Map<String, Object> sobre) {
        try {
            return json.writeValueAsString(sobre);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el evento", e);
        }
    }
}
