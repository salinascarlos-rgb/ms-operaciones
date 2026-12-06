package co.alumbrado.operaciones.infraestructura.eventos;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pasa los eventos pendientes de la tabla outbox al stream eventos.reportes de Redis (ADR-0009), en el orden en
 * que se guardaron. Cada mensaje del stream tiene dos campos: tipo y sobre (el JSON completo del evento).
 *
 * Entrega al menos una vez: si Redis falla a mitad de un lote, la transacción se deshace y los eventos que ya
 * habían salido se vuelven a enviar en el siguiente intento. Por eso los consumidores descartan repetidos por
 * event_id. FOR UPDATE SKIP LOCKED permite tener varias réplicas del servicio sin publicar dos veces a la vez.
 */
@Component
public class PublicadorOutbox {

    private static final Logger log = LoggerFactory.getLogger(PublicadorOutbox.class);
    private static final int LOTE = 100;

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;
    private final TransactionTemplate transaccion;
    private final String stream;

    public PublicadorOutbox(JdbcClient jdbc, StringRedisTemplate redis, TransactionTemplate transaccion,
                            @Value("${eventos.stream}") String stream) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.transaccion = transaccion;
        this.stream = stream;
    }

    /** @return cuántos eventos se publicaron */
    public int publicarPendientes() {
        Integer publicados = transaccion.execute(estado -> {
            List<Pendiente> pendientes = jdbc.sql("""
                            SELECT id, tipo, sobre::text AS sobre FROM outbox
                            WHERE publicado_en IS NULL
                            ORDER BY secuencia
                            LIMIT :lote
                            FOR UPDATE SKIP LOCKED
                            """)
                    .param("lote", LOTE)
                    .query((rs, n) -> new Pendiente(rs.getObject("id", UUID.class), rs.getString("tipo"),
                            rs.getString("sobre")))
                    .list();
            for (Pendiente p : pendientes) {
                redis.opsForStream().add(
                        StreamRecords.string(Map.of("tipo", p.tipo(), "sobre", p.sobre())).withStreamKey(stream));
                jdbc.sql("UPDATE outbox SET publicado_en = now() WHERE id = :id").param("id", p.id()).update();
            }
            return pendientes.size();
        });
        int total = publicados == null ? 0 : publicados;
        if (total > 0) {
            log.debug("Publicados {} eventos en {}", total, stream);
        }
        return total;
    }

    private record Pendiente(UUID id, String tipo, String sobre) {
    }
}
