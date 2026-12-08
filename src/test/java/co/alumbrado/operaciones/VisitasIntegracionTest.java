package co.alumbrado.operaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias;
import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias.UrlSubida;
import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias.Verificacion;
import co.alumbrado.operaciones.dominio.ReglasVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import co.alumbrado.operaciones.infraestructura.eventos.ConsumidorEventosReportes;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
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
 * Actions 13 y 14 (JS 3.2) contra PostgreSQL + PostGIS y Redis reales. S3 se simula: la prueba decide si una foto
 * está subida y si su hash coincide. Cada prueba usa su propio reporte, cuadrilla y técnicos.
 */
@SpringBootTest(properties = {"eventos.publicador.activo=false", "eventos.consumo.activo=false"})
@AutoConfigureMockMvc
@Testcontainers
class VisitasIntegracionTest {

    private static final LocalDate HOY = LocalDate.now(ZoneId.of("America/Bogota"));
    private static final String SHA_INTERVENIDA = "1".repeat(64);
    private static final String SHA_ENCENDIDA = "2".repeat(64);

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

    /** Orden lista para visitar: su id, su versión y el técnico de la cuadrilla. */
    private record OrdenDePrueba(long id, int version, String tecnico) {
    }

    @BeforeEach
    void simularS3() {
        when(almacen.firmarSubida(anyString(), anyString())).thenAnswer(i -> new UrlSubida(i.getArgument(0),
                "http://localhost:8334/alumbrado-evidencias/" + i.getArgument(0) + "?X-Amz-Signature=prueba",
                Instant.now().plus(15, ChronoUnit.MINUTES)));
        when(almacen.verificar(anyString(), anyString())).thenReturn(Verificacion.OK);
        when(almacen.confirmar(anyString())).thenAnswer(i -> ReglasVisita.claveDefinitiva(i.getArgument(0)));
        when(almacen.disponible()).thenReturn(true);
    }

    // ---------- Action 13: URLs de subida ----------

    @Test
    void firmaUnaUrlPorFotoConClaveEstableSoloParaLaCuadrillaDeLaOrden() throws Exception {
        OrdenDePrueba orden = ordenParaVisitar(7001, "AP-2026-VIS001", "Cuadrilla Visitas URLs", "tec-v1", "tec-v2");
        UUID operacion = UUID.randomUUID();
        String solicitud = solicitudUrls(operacion, orden.version());

        mvc.perform(conIdentidad(post("/ordenes/{id}/evidencias/urls", orden.id()), orden.tecnico(), "TECNICO")
                        .contentType(MediaType.APPLICATION_JSON).content(solicitud))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.urls", hasSize(2)))
                .andExpect(jsonPath("$.urls[0].tipo").value("INTERVENIDA"))
                .andExpect(jsonPath("$.urls[0].clave").value(clave(operacion, TipoFoto.INTERVENIDA, SHA_INTERVENIDA)))
                .andExpect(jsonPath("$.urls[1].url_subida", startsWith("http://localhost:8334/")))
                .andExpect(jsonPath("$.expira_en").exists());

        // Otro técnico, de otra cuadrilla, no puede subir fotos de esta orden.
        long otra = crearCuadrilla("Cuadrilla Visitas Ajena", 3.4500, -76.5300);
        asignarMiembros(otra, "tec-v9", "tec-v10").andExpect(status().isOk());
        mvc.perform(conIdentidad(post("/ordenes/{id}/evidencias/urls", orden.id()), "tec-v9", "TECNICO")
                        .contentType(MediaType.APPLICATION_JSON).content(solicitud))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ASIGNACION_INCOMPATIBLE"));

        // Si la orden cambió desde que la descargó, la app debe actualizar la jornada.
        mvc.perform(conIdentidad(post("/ordenes/{id}/evidencias/urls", orden.id()), orden.tecnico(), "TECNICO")
                        .contentType(MediaType.APPLICATION_JSON).content(solicitudUrls(operacion, orden.version() + 1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLICTO_VERSION"));

        mvc.perform(conIdentidad(post("/ordenes/{id}/evidencias/urls", orden.id()), "sup-1", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON).content(solicitud))
                .andExpect(status().isForbidden());
    }

    // ---------- Action 14: visita REPARADA ----------

    @Test
    void unaVisitaReparadaDejaLaOrdenEnRevisionYRepetirlaDevuelveLaMismaVisita() throws Exception {
        OrdenDePrueba orden = ordenParaVisitar(7101, "AP-2026-VIS101", "Cuadrilla Visitas Reparada", "tec-v3", "tec-v4");
        UUID operacion = UUID.randomUUID();
        // La foto de la luminaria encendida se tomó a unos 89 m del poste: queda la alerta para el auditor.
        String visita = visitaReparada(operacion, orden.version(), 3.4380);

        JsonNode respuesta = cuerpo(registrarVisita(orden, operacion, visita)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultado").value("REPARADA"))
                .andExpect(jsonPath("$.estado_orden").value("EN_REVISION"))
                .andExpect(jsonPath("$.alertas", contains("DISTANCIA_MAYOR_50M"))));
        long visitaId = respuesta.get("visita_id").asLong();

        assertThat(estadoDeLaOrden(orden.id())).isEqualTo("EN_REVISION");
        assertThat(jdbc.sql("SELECT clave_objeto FROM evidencia WHERE visita_id = :v ORDER BY tipo")
                .param("v", visitaId).query(String.class).list())
                .allSatisfy(c -> assertThat(c).startsWith("evidencias/" + operacion + "/"))
                .hasSize(2);
        JsonNode evento = ultimoEventoDelOutbox("ReparacionRegistrada").get("payload");
        assertThat(evento.get("visita_id").asLong()).isEqualTo(visitaId);
        assertThat(evento.get("tecnico_id").asText()).isEqualTo(orden.tecnico());
        assertThat(evento.get("claves_evidencia")).hasSize(2);
        assertThat(evento.get("alertas").get(0).asText()).isEqualTo("DISTANCIA_MAYOR_50M");

        // La app perdió la respuesta y reintenta: recibe la misma visita y no se publica nada nuevo.
        registrarVisita(orden, operacion, visita)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visita_id").value(visitaId))
                .andExpect(jsonPath("$.estado_orden").value("EN_REVISION"));
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE tipo = 'ReparacionRegistrada' AND entidad_id = :o")
                .param("o", orden.id()).query(Integer.class).single()).isEqualTo(1);

        // Una segunda visita, con otra operación, ya no puede cambiar una orden en revisión.
        UUID otra = UUID.randomUUID();
        registrarVisita(orden, otra, visitaReparada(otra, orden.version() + 1, 3.4372))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTADO_INCOMPATIBLE"));
    }

    @Test
    void siFaltaUnaFotoEnS3RespondeUnprocessableYNoGuardaNada() throws Exception {
        OrdenDePrueba orden = ordenParaVisitar(7201, "AP-2026-VIS201", "Cuadrilla Visitas Sin Foto", "tec-v5", "tec-v6");
        UUID operacion = UUID.randomUUID();
        when(almacen.verificar(eq(clave(operacion, TipoFoto.ENCENDIDA, SHA_ENCENDIDA)), anyString()))
                .thenReturn(Verificacion.NO_EXISTE);

        registrarVisita(orden, operacion, visitaReparada(operacion, orden.version(), 3.4372))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("FOTO_NO_SUBIDA"));

        assertThat(estadoDeLaOrden(orden.id())).isEqualTo("ASIGNADA");
        assertThat(jdbc.sql("SELECT count(*) FROM visita WHERE id_operacion = :op").param("op", operacion)
                .query(Integer.class).single()).isZero();
        verify(almacen, never()).confirmar(anyString());
    }

    // ---------- Action 14: visita NO_REPARADA ----------

    @Test
    void unaVisitaNoReparadaSuspendeLaOrdenConSuMotivo() throws Exception {
        OrdenDePrueba orden = ordenParaVisitar(7301, "AP-2026-VIS301", "Cuadrilla Visitas Suspendida", "tec-v7", "tec-v8");
        UUID operacion = UUID.randomUUID();

        // Sin motivo es un error de la app.
        registrarVisita(orden, operacion, visitaNoReparada(operacion, orden.version(), null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("MOTIVO_OBLIGATORIO"));
        // La cabecera debe ser el mismo id_operacion del cuerpo.
        mvc.perform(conIdentidad(post("/ordenes/{id}/visitas", orden.id()), orden.tecnico(), "TECNICO")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(visitaNoReparada(operacion, orden.version(), "ACCESO_IMPEDIDO")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("IDEMPOTENCY_KEY_DISTINTA"));

        registrarVisita(orden, operacion, visitaNoReparada(operacion, orden.version(), "ACCESO_IMPEDIDO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultado").value("NO_REPARADA"))
                .andExpect(jsonPath("$.estado_orden").value("SUSPENDIDA"))
                .andExpect(jsonPath("$.alertas", hasSize(0)));

        Map<String, Object> fila = jdbc.sql("SELECT estado, motivo_suspension FROM orden WHERE id = :id")
                .param("id", orden.id()).query().singleRow();
        assertThat(fila.get("estado")).isEqualTo("SUSPENDIDA");
        assertThat(fila.get("motivo_suspension")).isEqualTo("ACCESO_IMPEDIDO");
        JsonNode evento = ultimoEventoDelOutbox("VisitaSinReparacion").get("payload");
        assertThat(evento.get("orden_id").asLong()).isEqualTo(orden.id());
        assertThat(evento.get("motivo").asText()).isEqualTo("ACCESO_IMPEDIDO");
    }

    // ---------- Ayudas ----------

    /** Publica el reporte, crea la cuadrilla con sus técnicos de hoy y le asigna una ruta con ese reporte. */
    private OrdenDePrueba ordenParaVisitar(long reporteId, String radicado, String cuadrillaNombre, String tecnico,
                                           String auxiliar) throws Exception {
        publicar("ReporteRegistrado", reporteId, """
                {"reporte_id": %d, "radicado": "%s", "tipo": "PRINCIPAL", "principal_id": null, "luminaria_id": %d,
                 "poste_codigo": "P-%d", "poste_ubicacion": {"lat": 3.4372, "lon": -76.5225},
                 "ubicacion": {"lat": 3.4372, "lon": -76.5225}, "zona_id": 1, "tipo_falla": "APAGADA",
                 "prioridad": "ALTA", "vence_en": null, "canal": "MOVIL", "reincidencia_de": null}
                """.formatted(reporteId, radicado, reporteId, reporteId));
        consumidor.consumir();
        long cuadrilla = crearCuadrilla(cuadrillaNombre, 3.4400, -76.5250);
        asignarMiembros(cuadrilla, tecnico, auxiliar).andExpect(status().isOk());
        mvc.perform(conIdentidad(post("/rutas"), "sup-1", "SUPERVISOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cuadrilla_id\": %d, \"fecha\": \"%s\", \"radicados\": [\"%s\"]}"
                                .formatted(cuadrilla, HOY, radicado)))
                .andExpect(status().isCreated());
        JsonNode parada = cuerpo(mvc.perform(conIdentidad(get("/jornada"), tecnico, "TECNICO"))
                .andExpect(status().isOk())).get("paradas").get(0);
        return new OrdenDePrueba(parada.get("orden_id").asLong(), parada.get("version_orden").asInt(), tecnico);
    }

    private ResultActions registrarVisita(OrdenDePrueba orden, UUID operacion, String visita) throws Exception {
        return mvc.perform(conIdentidad(post("/ordenes/{id}/visitas", orden.id()), orden.tecnico(), "TECNICO")
                .header("Idempotency-Key", operacion.toString())
                .contentType(MediaType.APPLICATION_JSON).content(visita));
    }

    private static String solicitudUrls(UUID operacion, int version) {
        return """
                {"id_operacion": "%s", "ocurrida_en": "%s", "version_orden": %d, "fotos": [
                  {"tipo": "INTERVENIDA", "sha256": "%s"}, {"tipo": "ENCENDIDA", "sha256": "%s"}]}
                """.formatted(operacion, haceUnMinuto(), version, SHA_INTERVENIDA, SHA_ENCENDIDA);
    }

    /** La foto INTERVENIDA se toma junto al poste; la ENCENDIDA en la latitud indicada. */
    private static String visitaReparada(UUID operacion, int version, double latEncendida) {
        return """
                {"id_operacion": "%s", "version_orden": %d, "ocurrida_en": "%s", "resultado": "REPARADA",
                 "observaciones": "Se cambió la fotocelda", "evidencias": [
                  {"clave": "%s", "tipo": "INTERVENIDA", "sha256": "%s", "latitud": 3.4372, "longitud": -76.5225,
                   "tomada_en": "%s"},
                  {"clave": "%s", "tipo": "ENCENDIDA", "sha256": "%s", "latitud": %s, "longitud": -76.5225,
                   "tomada_en": "%s"}]}
                """.formatted(operacion, version, haceUnMinuto(),
                clave(operacion, TipoFoto.INTERVENIDA, SHA_INTERVENIDA), SHA_INTERVENIDA, haceUnMinuto(),
                clave(operacion, TipoFoto.ENCENDIDA, SHA_ENCENDIDA), SHA_ENCENDIDA, latEncendida, haceUnMinuto());
    }

    private static String visitaNoReparada(UUID operacion, int version, String motivo) {
        return """
                {"id_operacion": "%s", "version_orden": %d, "ocurrida_en": "%s", "resultado": "NO_REPARADA",
                 "motivo_no_reparacion": %s, "observaciones": "Portón cerrado"}
                """.formatted(operacion, version, haceUnMinuto(), motivo == null ? "null" : "\"" + motivo + "\"");
    }

    private static String clave(UUID operacion, TipoFoto tipo, String sha256) {
        return ReglasVisita.clavePendiente(operacion, tipo, sha256);
    }

    private static String haceUnMinuto() {
        return OffsetDateTime.now(ZoneId.of("America/Bogota")).minusMinutes(1).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private String estadoDeLaOrden(long ordenId) {
        return jdbc.sql("SELECT estado FROM orden WHERE id = :id").param("id", ordenId).query(String.class).single();
    }

    private void publicar(String tipo, long entidadId, String payload) {
        String sobre = """
                {"event_id": "%s", "tipo": "%s", "version_esquema": 1, "entidad_id": %d, "version_entidad": 0,
                 "ocurrido_en": "2026-12-05T10:00:00-05:00", "registrado_en": "2026-12-05T10:00:00-05:00",
                 "actor_id": "prueba", "actor_rol": "SISTEMA", "correlation_id": "%s", "causation_id": null,
                 "payload": %s}
                """.formatted(UUID.randomUUID(), tipo, entidadId, UUID.randomUUID(), payload);
        redis.opsForStream().add(StreamRecords.string(Map.of("tipo", tipo, "sobre", sobre))
                .withStreamKey("eventos.reportes"));
    }

    private long crearCuadrilla(String nombre, double lat, double lon) throws Exception {
        return cuerpo(mvc.perform(conIdentidad(post("/cuadrillas"), "adm-1", "ADMINISTRADOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\": \"%s\", \"zona_id\": 1, \"base\": {\"lat\": %s, \"lon\": %s}}"
                                .formatted(nombre, lat, lon)))
                .andExpect(status().isCreated())).get("id").asLong();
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
