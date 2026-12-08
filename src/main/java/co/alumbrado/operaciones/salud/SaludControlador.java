package co.alumbrado.operaciones.salud;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Salud del servicio (ADR-0016). /ping: el proceso vive. /health: db-operaciones, redis-eventos
 * y el bucket de evidencias en S3.
 */
@RestController
public class SaludControlador {

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;
    private final AlmacenEvidencias almacen;

    public SaludControlador(JdbcClient jdbc, StringRedisTemplate redis, AlmacenEvidencias almacen) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.almacen = almacen;
    }

    @GetMapping("/ping")
    public Map<String, String> ping() {
        return Map.of("estado", "ok");
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, String> dependencias = new LinkedHashMap<>();
        dependencias.put("db-operaciones", revisar(() -> jdbc.sql("SELECT 1").query(Integer.class).single() == 1));
        dependencias.put("redis-eventos", revisar(() -> "PONG".equalsIgnoreCase(
                redis.execute((RedisCallback<String>) c -> c.ping()))));
        dependencias.put("s3", revisar(almacen::disponible));
        boolean todoBien = dependencias.values().stream().allMatch("ok"::equals);
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("estado", todoBien ? "ok" : "degradado");
        cuerpo.put("dependencias", dependencias);
        return ResponseEntity.status(todoBien ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(cuerpo);
    }

    private static String revisar(BooleanSupplier prueba) {
        try {
            return prueba.getAsBoolean() ? "ok" : "falla";
        } catch (RuntimeException e) {
            return "falla";
        }
    }
}
