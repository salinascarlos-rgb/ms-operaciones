package co.alumbrado.operaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias;
import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias.Verificacion;
import co.alumbrado.operaciones.dominio.ReglasVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import co.alumbrado.operaciones.infraestructura.eventos.ConsumidorEventosReportes;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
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
 * Actions 8 y 10 (JS 4.2) y la saga 5: reasignar una orden a otra cuadrilla, aceptar la visita de la cuadrilla
 * anterior si ocurrió antes del traslado, y reprogramar una orden suspendida. S3 se simula con un mock.
 */
@SpringBootTest(properties = {"eventos.publicador.activo=false", "eventos.consumo.activo=false"})
@AutoConfigureMockMvc
@Testcontainers
class ReasignacionIntegracionTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDate HOY = LocalDate.now(BOGOTA);
    private static final String SHA_INTERVENIDA = "5".repeat(64);
    private static final String SHA_ENCENDIDA = "6".repeat(64);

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
    ObjectMapper json;

    @BeforeEach
    void simularS3() {
        when(almacen.verificar(anyString(), anyString())).thenReturn(Verificacion.OK);
        when(almacen.confirmar(anyString())).thenAnswer(i -> ReglasVisita.claveDefinitiva(i.getArgument(0)));
        when(almacen.disponible()).thenReturn(true);
    }

    // ---------- Action 8: reasignar ----------

    @Test
    void reasignarMueveLaParadaALaRutaDeLaOtraCuadrilla() throws Exception {
        long a = cuadrillaConTecnicos("Cuadrilla Reasignar A", "tec-r1", "tec-r2");
        long b = cuadrillaConTecnicos("Cuadrilla Reasignar B", "tec-r3", "tec-r4");
        long orden = ordenEnRuta(9001, "AP-2026-REA001", a, "tec-r1").get("orden_id").asLong();

        reasignar(orden, "{\"cuadrilla_destino_id\": %d}".formatted(b))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DESTINO_INVALIDO"));
        reasignar(orden, "{\"cuadrilla_destino_id\": %d, \"fecha_destino\": \"%s\"}".formatted(a, HOY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DESTINO_INVALIDO"));
        mvc.perform(conIdentidad(post("/ordenes/{id}/reasignar", orden), "tec-r1", "TECNICO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cuadrilla_destino_id\": %d, \"fecha_destino\": \"%s\"}".formatted(b, HOY)))
                .andExpect(status().isForbidden());

        JsonNode movida = cuerpo(reasignar(orden, "{\"cuadrilla_destino_id\": %d, \"fecha_destino\": \"%s\"}"
                .formatted(b, HOY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orden_id").value(orden))
                .andExpect(jsonPath("$.cuadrilla_id").value(b))
                .andExpect(jsonPath("$.posicion").value(1))
                .andExpect(jsonPath("$.estado").value("ASIGNADA")));

        // La cuadrilla A ya no la ve; la B sí.
        mvc.perform(conIdentidad(get("/jornada"), "tec-r2", "TECNICO"))
                .andExpect(jsonPath("$.paradas", hasSize(0)));
        mvc.perform(conIdentidad(get("/jornada"), "tec-r3", "TECNICO"))
                .andExpect(jsonPath("$.ruta_id").value(movida.get("ruta_id").asLong()))
                .andExpect(jsonPath("$.paradas[0].orden_id").value(orden));

        JsonNode evento = ultimoEventoDelOutbox("OrdenReasignada").get("payload");
        assertThat(evento.get("cuadrilla_anterior_id").asLong()).isEqualTo(a);
        assertThat(evento.get("cuadrilla_nueva_id").asLong()).isEqualTo(b);
    }

    // ---------- Saga 5: visita de la cuadrilla anterior ----------

    @Test
    void laVisitaDeLaCuadrillaAnteriorSeAceptaSiOcurrioAntesDelTraslado() throws Exception {
        long a = cuadrillaConTecnicos("Cuadrilla Saga5 A", "tec-s1", "tec-s2");
        long b = cuadrillaConTecnicos("Cuadrilla Saga5 B", "tec-s3", "tec-s4");
        JsonNode parada = ordenEnRuta(9101, "AP-2026-REA101", a, "tec-s1");
        long orden = parada.get("orden_id").asLong();
        int versionQueConociaA = parada.get("version_orden").asInt();

        reasignar(orden, "{\"cuadrilla_destino_id\": %d, \"fecha_destino\": \"%s\"}".formatted(b, HOY))
                .andExpect(status().isOk());

        // Una visita de A hecha después del traslado (un minuto después) no vale.
        UUID tarde = UUID.randomUUID();
        registrarVisita(orden, "tec-s1", tarde, versionQueConociaA, haceMinutos(-1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ASIGNACION_INCOMPATIBLE"));

        // La que hizo sin señal 20 minutos antes sí: la orden queda en revisión y B ya no debe ir.
        UUID antes = UUID.randomUUID();
        registrarVisita(orden, "tec-s1", antes, versionQueConociaA, haceMinutos(20))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado_orden").value("EN_REVISION"));
        mvc.perform(conIdentidad(get("/jornada"), "tec-s3", "TECNICO"))
                .andExpect(jsonPath("$.paradas", hasSize(0)));
        assertThat(jdbc.sql("SELECT motivo_retiro FROM parada WHERE orden_id = :o ORDER BY ruta_id DESC LIMIT 1")
                .param("o", orden).query(String.class).single()).isEqualTo("YA_ATENDIDA");
    }

    // ---------- Action 10: reprogramar ----------

    @Test
    void reprogramarReactivaUnaOrdenSuspendidaEnLaRutaIndicada() throws Exception {
        long a = cuadrillaConTecnicos("Cuadrilla Reprogramar A", "tec-p1", "tec-p2");
        long c = cuadrillaConTecnicos("Cuadrilla Reprogramar C", "tec-p3", "tec-p4");
        JsonNode parada = ordenEnRuta(9201, "AP-2026-REA201", a, "tec-p1");
        long orden = parada.get("orden_id").asLong();
        // La ruta de hoy de la cuadrilla C, con otra orden.
        long rutaC = ordenEnRuta(9202, "AP-2026-REA202", c, "tec-p3").get("ruta_id").asLong();

        reprogramar(orden, rutaC)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTADO_INCOMPATIBLE"));

        // La cuadrilla A no pudo: requiere otra cuadrilla.
        UUID op = UUID.randomUUID();
        mvc.perform(conIdentidad(post("/ordenes/{id}/visitas", orden), "tec-p1", "TECNICO")
                        .header("Idempotency-Key", op.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id_operacion": "%s", "version_orden": %d, "ocurrida_en": "%s",
                                 "resultado": "NO_REPARADA", "motivo_no_reparacion": "REQUIERE_OTRA_CUADRILLA"}
                                """.formatted(op, parada.get("version_orden").asInt(), haceMinutos(1))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado_orden").value("SUSPENDIDA"));

        reprogramar(orden, 999_999)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DESTINO_INVALIDO"));

        reprogramar(orden, rutaC)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ASIGNADA"))
                .andExpect(jsonPath("$.cuadrilla_id").value(c))
                .andExpect(jsonPath("$.ruta_id").value(rutaC))
                .andExpect(jsonPath("$.posicion").value(2));

        Map<String, Object> fila = jdbc.sql("SELECT estado, cuadrilla_id, motivo_suspension FROM orden WHERE id = :id")
                .param("id", orden).query().singleRow();
        assertThat(fila.get("estado")).isEqualTo("ASIGNADA");
        assertThat(((Number) fila.get("cuadrilla_id")).longValue()).isEqualTo(c);
        assertThat(fila.get("motivo_suspension")).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM reasignacion WHERE orden_id = :o").param("o", orden)
                .query(Integer.class).single()).isEqualTo(1);
        JsonNode evento = ultimoEventoDelOutbox("OrdenReprogramada").get("payload");
        assertThat(evento.get("ruta_id").asLong()).isEqualTo(rutaC);
        mvc.perform(conIdentidad(get("/jornada"), "tec-p4", "TECNICO"))
                .andExpect(jsonPath("$.paradas", hasSize(2)))
                .andExpect(jsonPath("$.paradas[1].orden_id").value(orden));
    }

    // ---------- Ayudas ----------

    private long cuadrillaConTecnicos(String nombre, String responsable, String auxiliar) throws Exception {
        long id = cuerpo(mvc.perform(conIdentidad(post("/cuadrillas"), "adm-1", "ADMINISTRADOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\": \"%s\", \"zona_id\": 1, \"base\": {\"lat\": 3.4400, \"lon\": -76.5250}}"
                                .formatted(nombre)))
                .andExpect(status().isCreated())).get("id").asLong();
        String miembros = """
                {"fecha": "%s", "miembros": [
                  {"usuario_idp": "%s", "nombre": "Responsable", "es_responsable": true},
                  {"usuario_idp": "%s", "nombre": "Auxiliar", "es_responsable": false}]}
                """.formatted(HOY, responsable, auxiliar);
        mvc.perform(conIdentidad(put("/cuadrillas/{id}/miembros", id), "adm-1", "ADMINISTRADOR")
                        .contentType(MediaType.APPLICATION_JSON).content(miembros))
                .andExpect(status().isOk());
        return id;
    }

    /** Publica el reporte, lo pone en la ruta de hoy de la cuadrilla y devuelve su parada (con ruta_id). */
    private JsonNode ordenEnRuta(long reporteId, String radicado, long cuadrilla, String tecnico) throws Exception {
        String sobre = """
                {"event_id": "%s", "tipo": "ReporteRegistrado", "version_esquema": 1, "entidad_id": %d,
                 "version_entidad": 0, "ocurrido_en": "2026-12-08T10:00:00-05:00",
                 "registrado_en": "2026-12-08T10:00:00-05:00", "actor_id": "prueba", "actor_rol": "SISTEMA",
                 "correlation_id": "%s", "causation_id": null,
                 "payload": {"reporte_id": %d, "radicado": "%s", "tipo": "PRINCIPAL", "principal_id": null,
                   "luminaria_id": %d, "poste_codigo": "P-%d", "poste_ubicacion": {"lat": 3.4372, "lon": -76.5225},
                   "ubicacion": {"lat": 3.4372, "lon": -76.5225}, "zona_id": 1, "tipo_falla": "APAGADA",
                   "prioridad": "ALTA", "vence_en": null, "canal": "MOVIL", "reincidencia_de": null}}
                """.formatted(UUID.randomUUID(), reporteId, UUID.randomUUID(), reporteId, radicado, reporteId,
                reporteId);
        redis.opsForStream().add(StreamRecords.string(Map.of("tipo", "ReporteRegistrado", "sobre", sobre))
                .withStreamKey("eventos.reportes"));
        consumidor.consumir();
        mvc.perform(conIdentidad(post("/rutas"), "sup-1", "SUPERVISOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cuadrilla_id\": %d, \"fecha\": \"%s\", \"radicados\": [\"%s\"]}"
                                .formatted(cuadrilla, HOY, radicado)))
                .andExpect(status().isCreated());
        JsonNode jornada = cuerpo(mvc.perform(conIdentidad(get("/jornada"), tecnico, "TECNICO"))
                .andExpect(status().isOk()));
        for (JsonNode p : jornada.get("paradas")) {
            if (radicado.equals(p.get("radicado").asText())) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) p).put("ruta_id", jornada.get("ruta_id").asLong());
                return p;
            }
        }
        throw new AssertionError("La parada de " + radicado + " no está en la jornada de " + tecnico);
    }

    private ResultActions registrarVisita(long orden, String tecnico, UUID operacion, int version, String ocurrida)
            throws Exception {
        String visita = """
                {"id_operacion": "%s", "version_orden": %d, "ocurrida_en": "%s", "resultado": "REPARADA",
                 "evidencias": [
                  {"clave": "%s", "tipo": "INTERVENIDA", "sha256": "%s", "tomada_en": "%s"},
                  {"clave": "%s", "tipo": "ENCENDIDA", "sha256": "%s", "tomada_en": "%s"}]}
                """.formatted(operacion, version, ocurrida,
                ReglasVisita.clavePendiente(operacion, TipoFoto.INTERVENIDA, SHA_INTERVENIDA), SHA_INTERVENIDA, ocurrida,
                ReglasVisita.clavePendiente(operacion, TipoFoto.ENCENDIDA, SHA_ENCENDIDA), SHA_ENCENDIDA, ocurrida);
        return mvc.perform(conIdentidad(post("/ordenes/{id}/visitas", orden), tecnico, "TECNICO")
                .header("Idempotency-Key", operacion.toString())
                .contentType(MediaType.APPLICATION_JSON).content(visita));
    }

    private ResultActions reasignar(long orden, String cuerpo) throws Exception {
        return mvc.perform(conIdentidad(post("/ordenes/{id}/reasignar", orden), "sup-1", "SUPERVISOR")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions reprogramar(long orden, long ruta) throws Exception {
        return mvc.perform(conIdentidad(post("/ordenes/{id}/reprogramar", orden), "sup-1", "SUPERVISOR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"ruta_destino_id\": %d}".formatted(ruta)));
    }

    private static String haceMinutos(int minutos) {
        return OffsetDateTime.now(BOGOTA).minusMinutes(minutos).truncatedTo(ChronoUnit.SECONDS).toString();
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
