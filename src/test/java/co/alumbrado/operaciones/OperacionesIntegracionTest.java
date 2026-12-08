package co.alumbrado.operaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias;
import co.alumbrado.operaciones.infraestructura.eventos.ConsumidorEventosReportes;
import co.alumbrado.operaciones.infraestructura.eventos.PublicadorOutbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Prueba de punta a punta contra PostgreSQL + PostGIS y Redis reales (Testcontainers). Los eventos de ms-reportes
 * se simulan escribiéndolos en el stream eventos.reportes. Cada prueba usa sus propios reportes y cuadrillas,
 * porque comparten la base.
 */
@SpringBootTest(properties = {"eventos.publicador.activo=false", "eventos.consumo.activo=false"})
@AutoConfigureMockMvc
@Testcontainers
class OperacionesIntegracionTest {

    private static final LocalDate HOY = LocalDate.now(ZoneId.of("America/Bogota"));

    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", DB::getJdbcUrl);
        r.add("spring.datasource.username", DB::getUsername);
        r.add("spring.datasource.password", DB::getPassword);
        r.add("spring.data.redis.url", () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    }

    /** S3 se simula; las visitas y sus fotos se prueban en VisitasIntegracionTest. */
    @MockBean
    AlmacenEvidencias almacen;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    ConsumidorEventosReportes consumidor;

    @Autowired
    PublicadorOutbox publicador;

    @Autowired
    ObjectMapper json;

    // ---------- Proyección reporte_asignable ----------

    @Test
    void laProyeccionSeAlimentaDeLosEventosYNoRepiteEventos() throws Exception {
        UUID eventId = UUID.randomUUID();
        publicar(eventId, "ReporteRegistrado", 1001, principal(1001, "AP-2026-OPS001", "NORMAL", 3.4372, -76.5225));
        publicar(eventId, "ReporteRegistrado", 1001, principal(1001, "AP-2026-OPS001", "NORMAL", 3.4372, -76.5225));
        consumidor.consumir();

        var fila = jdbc.sql("SELECT radicado, prioridad, cantidad_reportes, asignable, poste_codigo FROM reporte_asignable"
                + " WHERE reporte_id = 1001").query().singleRow();
        assertThat(fila.get("radicado")).isEqualTo("AP-2026-OPS001");
        assertThat(fila.get("cantidad_reportes")).isEqualTo(1);
        assertThat(fila.get("asignable")).isEqualTo(true);
        assertThat(fila.get("poste_codigo")).isEqualTo("P-1001");

        // Un vinculado suma un reporte al principal; un cambio de prioridad se refleja.
        publicar(UUID.randomUUID(), "ReporteRegistrado", 1002, """
                {"reporte_id": 1002, "radicado": "AP-2026-OPS002", "tipo": "VINCULADO", "principal_id": 1001,
                 "prioridad": null, "ubicacion": {"lat": 3.4372, "lon": -76.5225}}""");
        publicar(UUID.randomUUID(), "ReportePriorizado", 1001, """
                {"reporte_id": 1001, "prioridad": "ALTA", "motivo": "CINCO_O_MAS_VINCULADOS",
                 "vence_en": "2026-12-10T08:00:00-05:00"}""");
        consumidor.consumir();
        var actualizado = jdbc.sql("SELECT cantidad_reportes, prioridad FROM reporte_asignable WHERE reporte_id = 1001")
                .query().singleRow();
        assertThat(actualizado.get("cantidad_reportes")).isEqualTo(2);
        assertThat(actualizado.get("prioridad")).isEqualTo("ALTA");
        assertThat(jdbc.sql("SELECT count(*) FROM evento_procesado WHERE event_id = :id").param("id", eventId)
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void unEventoQueFallaCincoVecesVaAEventosFallidosYNoBloqueaElStream() throws Exception {
        redis.opsForStream().add(StreamRecords.string(Map.of("tipo", "Roto", "sobre", "{no es json"))
                .withStreamKey("eventos.reportes"));
        publicar(UUID.randomUUID(), "ReporteRegistrado", 1101, principal(1101, "AP-2026-OPS101", "NORMAL", 3.43, -76.52));
        for (int i = 0; i < 5; i++) {
            consumidor.consumir();
        }
        consumidor.consumir();
        List<MapRecord<String, Object, Object>> fallidos = redis.opsForStream().range("eventos.fallidos",
                Range.unbounded());
        assertThat(fallidos).isNotEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM reporte_asignable WHERE reporte_id = 1101")
                .query(Integer.class).single()).isEqualTo(1);
    }

    // ---------- Cuadrillas ----------

    @Test
    void administraCuadrillasYUnTecnicoSoloEstaEnUnaCuadrillaPorDia() throws Exception {
        long id = crearCuadrilla("Cuadrilla Prueba A", 3.4400, -76.5250);
        mvc.perform(conIdentidad(post("/cuadrillas"), "adm-1", "ADMINISTRADOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuadrillaJson("cuadrilla prueba a", 3.44, -76.52)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("NOMBRE_REPETIDO"));

        asignarMiembros(id, "tec-a1", "tec-a2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.miembros", hasSize(2)))
                .andExpect(jsonPath("$.miembros[0].usuario_idp").value("tec-a1"))
                .andExpect(jsonPath("$.miembros[0].es_responsable").value(true));

        long otra = crearCuadrilla("Cuadrilla Prueba B", 3.4500, -76.5300);
        asignarMiembros(otra, "tec-a2", "tec-b1")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("TECNICO_EN_OTRA_CUADRILLA"));

        mvc.perform(conIdentidad(get("/cuadrillas"), "sup-1", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre == 'Cuadrilla Prueba A')].miembros[0].usuario_idp").value("tec-a1"));

        mvc.perform(conIdentidad(post("/cuadrillas"), "tec-a1", "TECNICO").contentType(MediaType.APPLICATION_JSON)
                        .content(cuadrillaJson("Otra", 3.44, -76.52)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ROL_NO_AUTORIZADO"));
        mvc.perform(post("/cuadrillas").contentType(MediaType.APPLICATION_JSON).content(cuadrillaJson("Otra", 3.44, -76.52)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("IDENTIDAD_AUSENTE"));
    }

    // ---------- Saga 1: sugerir, asignar y compensación C1 ----------

    @Test
    void asignaUnaRutaYCancelaLaOrdenQueMsReportesRechaza() throws Exception {
        publicar(UUID.randomUUID(), "ReporteRegistrado", 2001, principal(2001, "AP-2026-OPS201", "NORMAL", 3.4410, -76.5250, 21));
        publicar(UUID.randomUUID(), "ReporteRegistrado", 2002, principal(2002, "AP-2026-OPS202", "ALTA", 3.4420, -76.5250, 21));
        publicar(UUID.randomUUID(), "ReporteRegistrado", 2003, """
                {"reporte_id": 2003, "radicado": "AP-2026-OPS203", "tipo": "PRINCIPAL", "poste_codigo": null,
                 "poste_ubicacion": null, "ubicacion": {"lat": 3.4415, "lon": -76.5251}, "zona_id": 21,
                 "prioridad": "NORMAL", "vence_en": null}""");
        consumidor.consumir();
        long cuadrilla = crearCuadrilla("Cuadrilla Prueba Ruta", 3.4400, -76.5250);
        asignarMiembros(cuadrilla, "tec-r1", "tec-r2").andExpect(status().isOk());

        // La sugerencia empieza por la prioridad ALTA y no incluye el reporte sin luminaria identificada.
        mvc.perform(conIdentidad(get("/rutas/sugerencia"), "sup-1", "SUPERVISOR").param("zona", "21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paradas", hasSize(2)))
                .andExpect(jsonPath("$[0].cuadrilla_id").value(notNullValue()))
                .andExpect(jsonPath("$[0].paradas[0].radicado").value("AP-2026-OPS202"))
                .andExpect(jsonPath("$[0].paradas[?(@.radicado == 'AP-2026-OPS203')]").isEmpty());

        JsonNode ruta = cuerpo(asignarRuta(cuadrilla, "AP-2026-OPS201", "AP-2026-OPS202")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ordenes", hasSize(2)))
                .andExpect(jsonPath("$.ordenes[0].posicion").value(1))
                .andExpect(jsonPath("$.ordenes[0].estado").value("ASIGNADA")));
        long ordenRechazada = ruta.get("ordenes").get(0).get("orden_id").asLong();

        asignarRuta(cuadrilla, "AP-2026-OPS201").andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ORDEN_ACTIVA"));
        asignarRuta(cuadrilla, "AP-2026-OPS203").andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("LUMINARIA_PENDIENTE"));
        asignarRuta(cuadrilla, "AP-2026-NOEXIS").andExpect(status().isNotFound());

        JsonNode evento = ultimoEventoDelOutbox("RutaAsignada");
        assertThat(evento.get("payload").get("ordenes")).hasSize(2);
        assertThat(evento.get("actor_rol").asText()).isEqualTo("SUPERVISOR");

        // Compensación C1: ms-reportes no pudo programar el primer reporte.
        UUID rechazo = UUID.randomUUID();
        publicar(rechazo, "ProgramacionRechazada", 2001,
                "{\"reporte_id\": 2001, \"orden_id\": " + ordenRechazada + ", \"motivo\": \"YA_PROGRAMADO\"}");
        publicar(UUID.randomUUID(), "ProgramacionRechazada", 2001,
                "{\"reporte_id\": 2001, \"orden_id\": " + ordenRechazada + ", \"motivo\": \"YA_PROGRAMADO\"}");
        consumidor.consumir();

        var orden = jdbc.sql("SELECT estado, motivo_cancelacion FROM orden WHERE id = :id").param("id", ordenRechazada)
                .query().singleRow();
        assertThat(orden.get("estado")).isEqualTo("CANCELADA");
        assertThat(orden.get("motivo_cancelacion")).isEqualTo("PROGRAMACION_RECHAZADA");
        // La parada que queda se renumera desde 1.
        assertThat(jdbc.sql("SELECT posicion FROM parada WHERE ruta_id = :r AND vigente")
                .param("r", ruta.get("ruta_id").asLong()).query(Integer.class).list()).containsExactly(1);
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE tipo = 'OrdenCancelada' AND entidad_id = :id")
                .param("id", ordenRechazada).query(Integer.class).single()).isEqualTo(1);
        JsonNode cancelada = ultimoEventoDelOutbox("OrdenCancelada");
        assertThat(cancelada.get("causation_id").asText()).isEqualTo(rechazo.toString());
        assertThat(cancelada.get("actor_rol").asText()).isEqualTo("SISTEMA");
    }

    // ---------- Saga 4 y saga 6 ----------

    @Test
    void laAnulacionDelReporteCancelaSuOrdenYElSupervisorPuedeRetirarOtra() throws Exception {
        publicar(UUID.randomUUID(), "ReporteRegistrado", 3001, principal(3001, "AP-2026-OPS301", "NORMAL", 3.4430, -76.5250));
        publicar(UUID.randomUUID(), "ReporteRegistrado", 3002, principal(3002, "AP-2026-OPS302", "NORMAL", 3.4431, -76.5251));
        consumidor.consumir();
        long cuadrilla = crearCuadrilla("Cuadrilla Prueba Anulacion", 3.4400, -76.5250);
        JsonNode ruta = cuerpo(asignarRuta(cuadrilla, "AP-2026-OPS301", "AP-2026-OPS302").andExpect(status().isCreated()));
        long orden301 = ruta.get("ordenes").get(0).get("orden_id").asLong();
        long orden302 = ruta.get("ordenes").get(1).get("orden_id").asLong();

        publicar(UUID.randomUUID(), "ReporteAnulado", 3001,
                "{\"reporte_id\": 3001, \"motivo\": \"REPORTE_FALSO\", \"vinculados_ids\": []}");
        consumidor.consumir();
        assertThat(jdbc.sql("SELECT motivo_cancelacion FROM orden WHERE id = :id").param("id", orden301)
                .query(String.class).single()).isEqualTo("ANULACION");
        assertThat(jdbc.sql("SELECT asignable FROM reporte_asignable WHERE reporte_id = 3001")
                .query(Boolean.class).single()).isFalse();

        mvc.perform(conIdentidad(post("/ordenes/{id}/retirar", orden302), "sup-1", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orden_id").value(orden302))
                .andExpect(jsonPath("$.estado").value("CANCELADA"));
        mvc.perform(conIdentidad(post("/ordenes/{id}/retirar", orden302), "sup-1", "SUPERVISOR"))
                .andExpect(status().isConflict());
        assertThat(ultimoEventoDelOutbox("OrdenCancelada").get("payload").get("motivo").asText())
                .isEqualTo("RETIRADA_POR_SUPERVISOR");
    }

    // ---------- Jornada del técnico ----------

    @Test
    void elTecnicoVeSuRutaIniciaYFinalizaLaJornadaYLoPendientePasaAMañana() throws Exception {
        publicar(UUID.randomUUID(), "ReporteRegistrado", 4001, principal(4001, "AP-2026-OPS401", "EMERGENCIA", 3.4440, -76.5250));
        consumidor.consumir();
        long cuadrilla = crearCuadrilla("Cuadrilla Prueba Jornada", 3.4400, -76.5250);
        asignarMiembros(cuadrilla, "tec-j1", "tec-j2").andExpect(status().isOk());
        long rutaHoy = cuerpo(asignarRuta(cuadrilla, "AP-2026-OPS401").andExpect(status().isCreated()))
                .get("ruta_id").asLong();

        mvc.perform(conIdentidad(get("/jornada"), "tec-j2", "TECNICO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruta_id").value(rutaHoy))
                .andExpect(jsonPath("$.jornada_id").value(nullValue()))
                .andExpect(jsonPath("$.paradas", hasSize(1)))
                .andExpect(jsonPath("$.paradas[0].radicado").value("AP-2026-OPS401"))
                .andExpect(jsonPath("$.paradas[0].prioridad").value("EMERGENCIA"))
                .andExpect(jsonPath("$.paradas[0].ubicacion.lat").value(3.444));

        mvc.perform(conIdentidad(post("/jornada/iniciar"), "tec-j1", "TECNICO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.iniciada_en").value(notNullValue()));
        mvc.perform(conIdentidad(post("/jornada/iniciar"), "tec-j2", "TECNICO"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("JORNADA_YA_INICIADA"));
        assertThat(ultimoEventoDelOutbox("JornadaIniciada").get("payload").get("tecnicos_ids")).hasSize(2);

        mvc.perform(conIdentidad(post("/jornada/finalizar"), "tec-j1", "TECNICO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ordenes_trasladadas", hasSize(1)))
                .andExpect(jsonPath("$.ordenes_trasladadas[0].ruta_origen_id").value(rutaHoy));
        mvc.perform(conIdentidad(post("/jornada/finalizar"), "tec-j1", "TECNICO"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("JORNADA_YA_FINALIZADA"));

        Integer paradasManana = jdbc.sql("""
                        SELECT count(*) FROM parada p JOIN ruta r ON r.id = p.ruta_id
                        WHERE r.cuadrilla_id = :c AND r.fecha = :f AND p.vigente
                        """).param("c", cuadrilla).param("f", HOY.plusDays(1)).query(Integer.class).single();
        assertThat(paradasManana).isEqualTo(1);

        mvc.perform(conIdentidad(get("/jornada"), "tec-sin-cuadrilla", "TECNICO"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("SIN_CUADRILLA_HOY"));
    }

    // ---------- Publicación y salud ----------

    @Test
    void losEventosDelOutboxSalenAlStreamEventosOperaciones() throws Exception {
        publicar(UUID.randomUUID(), "ReporteRegistrado", 5001, principal(5001, "AP-2026-OPS501", "NORMAL", 3.4450, -76.5250));
        consumidor.consumir();
        long cuadrilla = crearCuadrilla("Cuadrilla Prueba Publicacion", 3.4400, -76.5250);
        asignarRuta(cuadrilla, "AP-2026-OPS501").andExpect(status().isCreated());
        while (publicador.publicarPendientes() > 0) {
            // publica todo lo pendiente
        }
        List<MapRecord<String, Object, Object>> mensajes = redis.opsForStream().range("eventos.operaciones",
                Range.unbounded());
        assertThat(mensajes).anySatisfy(m -> assertThat(m.getValue().get("tipo")).isEqualTo("RutaAsignada"));
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE publicado_en IS NULL").query(Integer.class).single())
                .isZero();
    }

    @Test
    void pingYHealth() throws Exception {
        when(almacen.disponible()).thenReturn(true);
        mvc.perform(get("/ping")).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("ok"));
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dependencias['db-operaciones']").value("ok"))
                .andExpect(jsonPath("$.dependencias['redis-eventos']").value("ok"))
                .andExpect(jsonPath("$.dependencias['s3']").value("ok"));
    }

    // ---------- Ayudas ----------

    private static String principal(long id, String radicado, String prioridad, double lat, double lon) {
        return principal(id, radicado, prioridad, lat, lon, 1);
    }

    private static String principal(long id, String radicado, String prioridad, double lat, double lon, int zona) {
        return """
                {"reporte_id": %d, "radicado": "%s", "tipo": "PRINCIPAL", "principal_id": null, "luminaria_id": %d,
                 "poste_codigo": "P-%d", "poste_ubicacion": {"lat": %s, "lon": %s},
                 "ubicacion": {"lat": %s, "lon": %s}, "zona_id": %d, "tipo_falla": "APAGADA", "prioridad": "%s",
                 "vence_en": null, "canal": "MOVIL", "reincidencia_de": null}
                """.formatted(id, radicado, id, id, lat, lon, lat, lon, zona, prioridad);
    }

    private void publicar(UUID eventId, String tipo, long entidadId, String payload) {
        String sobre = """
                {"event_id": "%s", "tipo": "%s", "version_esquema": 1, "entidad_id": %d, "version_entidad": 0,
                 "ocurrido_en": "2026-12-05T10:00:00-05:00", "registrado_en": "2026-12-05T10:00:00-05:00",
                 "actor_id": "prueba", "actor_rol": "SISTEMA", "correlation_id": "%s", "causation_id": null,
                 "payload": %s}
                """.formatted(eventId, tipo, entidadId, UUID.randomUUID(), payload);
        redis.opsForStream().add(StreamRecords.string(Map.of("tipo", tipo, "sobre", sobre))
                .withStreamKey("eventos.reportes"));
    }

    private long crearCuadrilla(String nombre, double lat, double lon) throws Exception {
        return cuerpo(mvc.perform(conIdentidad(post("/cuadrillas"), "adm-1", "ADMINISTRADOR")
                        .contentType(MediaType.APPLICATION_JSON).content(cuadrillaJson(nombre, lat, lon)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value(nombre))).get("id").asLong();
    }

    private static String cuadrillaJson(String nombre, double lat, double lon) {
        return "{\"nombre\": \"%s\", \"zona_id\": 1, \"base\": {\"lat\": %s, \"lon\": %s}}".formatted(nombre, lat, lon);
    }

    private ResultActions asignarMiembros(long cuadrilla, String responsable, String otro) throws Exception {
        String cuerpo = """
                {"fecha": "%s", "miembros": [
                  {"usuario_idp": "%s", "nombre": "Responsable", "es_responsable": true},
                  {"usuario_idp": "%s", "nombre": "Auxiliar", "es_responsable": false}]}
                """.formatted(HOY, responsable, otro);
        return mvc.perform(conIdentidad(put("/cuadrillas/{id}/miembros", cuadrilla), "adm-1", "ADMINISTRADOR")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions asignarRuta(long cuadrilla, String... radicados) throws Exception {
        String lista = String.join("\", \"", radicados);
        return mvc.perform(conIdentidad(post("/rutas"), "sup-1", "SUPERVISOR").contentType(MediaType.APPLICATION_JSON)
                .content("{\"cuadrilla_id\": %d, \"fecha\": \"%s\", \"radicados\": [\"%s\"]}"
                        .formatted(cuadrilla, HOY, lista)));
    }

    private JsonNode ultimoEventoDelOutbox(String tipo) throws Exception {
        String sobre = jdbc.sql("SELECT sobre::text FROM outbox WHERE tipo = :tipo ORDER BY secuencia DESC LIMIT 1")
                .param("tipo", tipo).query(String.class).single();
        return json.readTree(sobre);
    }

    private JsonNode cuerpo(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder b, String usuario,
                                                              String rol) {
        return b.header("X-Usuario-Id", usuario).header("X-Usuario-Rol", rol)
                .header("X-Correlation-Id", UUID.randomUUID().toString());
    }
}
