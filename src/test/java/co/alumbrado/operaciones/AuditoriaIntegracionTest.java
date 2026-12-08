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
 * Query 8 y Actions 15 y 16 (JS 5.1 y 5.2), con las sagas 2 y 3: la visita solo entra a la cola del auditor cuando
 * ms-reportes confirma ReporteReparado, y sale de ella con el dictamen o con ReparacionNoAplicada. Los eventos de
 * ms-reportes se simulan en el stream; S3 se simula con un mock.
 */
@SpringBootTest(properties = {"eventos.publicador.activo=false", "eventos.consumo.activo=false"})
@AutoConfigureMockMvc
@Testcontainers
class AuditoriaIntegracionTest {

    private static final LocalDate HOY = LocalDate.now(ZoneId.of("America/Bogota"));
    private static final String SHA_INTERVENIDA = "3".repeat(64);
    private static final String SHA_ENCENDIDA = "4".repeat(64);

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

    /** Visita REPARADA ya registrada por el técnico. */
    private record VisitaDePrueba(long reporteId, long ordenId, long visitaId, String tecnico) {
    }

    @BeforeEach
    void simularS3() {
        when(almacen.verificar(anyString(), anyString())).thenReturn(Verificacion.OK);
        when(almacen.confirmar(anyString())).thenAnswer(i -> ReglasVisita.claveDefinitiva(i.getArgument(0)));
        when(almacen.firmarLectura(anyString())).thenAnswer(i ->
                "http://localhost:8334/alumbrado-evidencias/" + i.getArgument(0) + "?X-Amz-Signature=lectura");
        when(almacen.disponible()).thenReturn(true);
    }

    // ---------- Query 8 y Action 15: aprobar ----------

    @Test
    void laVisitaEntraALaColaConReporteReparadoYAlAprobarlaLaOrdenQuedaAprobada() throws Exception {
        VisitaDePrueba v = visitaReparada(8001, "AP-2026-AUD001", "Cuadrilla Auditoria Aprobar", "tec-a1", "tec-a2");

        // Antes de que ms-reportes confirme ReporteReparado no se puede auditar.
        mvc.perform(conIdentidad(get("/auditoria/pendientes"), "aud-1", "AUDITOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.visita_id == %d)]".formatted(v.visitaId()), hasSize(0)));
        mvc.perform(conIdentidad(post("/auditoria/{id}/aprobar", v.visitaId()), "aud-1", "AUDITOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("VISITA_NO_PENDIENTE"));

        reporteReparado(v);
        mvc.perform(conIdentidad(get("/auditoria/pendientes"), "sup-1", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.visita_id == %d)]".formatted(v.visitaId()), hasSize(1)))
                .andExpect(jsonPath("$[?(@.visita_id == %d)].poste_codigo".formatted(v.visitaId()))
                        .value("P-" + v.reporteId()))
                .andExpect(jsonPath("$[?(@.visita_id == %d)].fotos[*].url_lectura".formatted(v.visitaId()),
                        hasSize(2)));
        mvc.perform(conIdentidad(get("/auditoria/pendientes"), v.tecnico(), "TECNICO"))
                .andExpect(status().isForbidden());

        // Quien registró la visita no puede aprobarla, aunque tenga el rol de auditor.
        mvc.perform(conIdentidad(post("/auditoria/{id}/aprobar", v.visitaId()), v.tecnico(), "AUDITOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("VISITA_PROPIA"));

        mvc.perform(conIdentidad(post("/auditoria/{id}/aprobar", v.visitaId()), "aud-1", "AUDITOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visita_id").value(v.visitaId()))
                .andExpect(jsonPath("$.dictamen").value("APROBADA"))
                .andExpect(jsonPath("$.estado_orden").value("APROBADA"));

        assertThat(estadoDeLaOrden(v.ordenId())).isEqualTo("APROBADA");
        JsonNode evento = ultimoEventoDelOutbox("CierreAprobado").get("payload");
        assertThat(evento.get("visita_id").asLong()).isEqualTo(v.visitaId());
        assertThat(evento.get("auditor_id").asText()).isEqualTo("aud-1");

        // Un solo dictamen por visita, y ya no aparece en la cola.
        mvc.perform(conIdentidad(post("/auditoria/{id}/aprobar", v.visitaId()), "aud-2", "AUDITOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("VISITA_YA_AUDITADA"));
        mvc.perform(conIdentidad(get("/auditoria/pendientes"), "aud-1", "AUDITOR"))
                .andExpect(jsonPath("$[?(@.visita_id == %d)]".formatted(v.visitaId()), hasSize(0)));
        mvc.perform(conIdentidad(post("/auditoria/{id}/aprobar", 999_999), "aud-1", "AUDITOR"))
                .andExpect(status().isNotFound());
    }

    // ---------- Action 16: rechazar (saga 3) ----------

    @Test
    void alRechazarLaOrdenVuelveDePrimeraALaRutaDeLaCuadrillaConLaObservacion() throws Exception {
        // La cuadrilla tiene dos paradas; se repara la segunda y el auditor la rechaza.
        publicar("ReporteRegistrado", 8101, principal(8101, "AP-2026-AUD101", 3.4390, -76.5250));
        VisitaDePrueba v = visitaReparada(8102, "AP-2026-AUD102", "Cuadrilla Auditoria Rechazar", "tec-a3", "tec-a4",
                "AP-2026-AUD101");
        reporteReparado(v);

        mvc.perform(conIdentidad(post("/auditoria/{id}/rechazar", v.visitaId()), "aud-1", "AUDITOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"observacion\": \"\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(conIdentidad(post("/auditoria/{id}/rechazar", v.visitaId()), "aud-1", "AUDITOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"observacion\": \"La foto encendida es de otro poste\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dictamen").value("RECHAZADA"))
                .andExpect(jsonPath("$.observacion").value("La foto encendida es de otro poste"))
                .andExpect(jsonPath("$.estado_orden").value("ASIGNADA"));

        // La jornada de hoy no se ha iniciado: la orden rechazada queda de primera hoy, con la observación.
        mvc.perform(conIdentidad(get("/jornada"), v.tecnico(), "TECNICO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paradas", hasSize(2)))
                .andExpect(jsonPath("$.paradas[0].orden_id").value(v.ordenId()))
                .andExpect(jsonPath("$.paradas[0].posicion").value(1))
                .andExpect(jsonPath("$.paradas[0].observacion_auditor").value("La foto encendida es de otro poste"))
                .andExpect(jsonPath("$.paradas[1].radicado").value("AP-2026-AUD101"))
                .andExpect(jsonPath("$.paradas[1].posicion").value(2));

        JsonNode evento = ultimoEventoDelOutbox("CierreRechazado").get("payload");
        assertThat(evento.get("orden_id").asLong()).isEqualTo(v.ordenId());
        assertThat(evento.get("observacion").asText()).isEqualTo("La foto encendida es de otro poste");
    }

    // ---------- Saga 2: ReparacionNoAplicada ----------

    @Test
    void conReparacionNoAplicadaLaOrdenSeCancelaYLaVisitaNuncaLlegaAlAuditor() throws Exception {
        VisitaDePrueba v = visitaReparada(8201, "AP-2026-AUD201", "Cuadrilla Auditoria Anulada", "tec-a5", "tec-a6");

        publicar("ReparacionNoAplicada", v.reporteId(), """
                {"reporte_id": %d, "orden_id": %d, "visita_id": %d, "motivo": "REPORTE_ANULADO"}
                """.formatted(v.reporteId(), v.ordenId(), v.visitaId()));
        // ReporteAnulado y un ReporteReparado atrasado no cambian nada: la orden se cancela una sola vez.
        publicar("ReporteAnulado", v.reporteId(), """
                {"reporte_id": %d, "motivo": "REPORTE_FALSO", "vinculados_ids": []}""".formatted(v.reporteId()));
        reporteReparado(v);

        Map<String, Object> orden = jdbc.sql("SELECT estado, motivo_cancelacion FROM orden WHERE id = :id")
                .param("id", v.ordenId()).query().singleRow();
        assertThat(orden.get("estado")).isEqualTo("CANCELADA");
        assertThat(orden.get("motivo_cancelacion")).isEqualTo("REPARACION_NO_APLICADA");
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE tipo = 'OrdenCancelada' AND entidad_id = :o")
                .param("o", v.ordenId()).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT sin_efecto FROM visita WHERE id = :v").param("v", v.visitaId())
                .query(Boolean.class).single()).isTrue();

        mvc.perform(conIdentidad(get("/auditoria/pendientes"), "aud-1", "AUDITOR"))
                .andExpect(jsonPath("$[?(@.visita_id == %d)]".formatted(v.visitaId()), hasSize(0)));
        mvc.perform(conIdentidad(post("/auditoria/{id}/aprobar", v.visitaId()), "aud-1", "AUDITOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("VISITA_NO_PENDIENTE"));
    }

    // ---------- Ayudas ----------

    /**
     * Publica el reporte, arma la cuadrilla del día con la ruta (los radicados previos van primero) y registra la
     * visita REPARADA del técnico responsable, con las fotos junto al poste.
     */
    private VisitaDePrueba visitaReparada(long reporteId, String radicado, String cuadrillaNombre, String tecnico,
                                          String auxiliar, String... radicadosPrevios) throws Exception {
        publicar("ReporteRegistrado", reporteId, principal(reporteId, radicado, 3.4372, -76.5225));
        consumidor.consumir();
        long cuadrilla = crearCuadrilla(cuadrilla(cuadrillaNombre));
        asignarMiembros(cuadrilla, tecnico, auxiliar).andExpect(status().isOk());
        String[] radicados = new String[radicadosPrevios.length + 1];
        System.arraycopy(radicadosPrevios, 0, radicados, 0, radicadosPrevios.length);
        radicados[radicadosPrevios.length] = radicado;
        mvc.perform(conIdentidad(post("/rutas"), "sup-1", "SUPERVISOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cuadrilla_id\": %d, \"fecha\": \"%s\", \"radicados\": [\"%s\"]}"
                                .formatted(cuadrilla, HOY, String.join("\", \"", radicados))))
                .andExpect(status().isCreated());

        JsonNode paradas = cuerpo(mvc.perform(conIdentidad(get("/jornada"), tecnico, "TECNICO"))
                .andExpect(status().isOk())).get("paradas");
        JsonNode parada = null;
        for (JsonNode p : paradas) {
            if (radicado.equals(p.get("radicado").asText())) {
                parada = p;
            }
        }
        assertThat(parada).isNotNull();
        long ordenId = parada.get("orden_id").asLong();

        UUID operacion = UUID.randomUUID();
        String ahora = OffsetDateTime.now(ZoneId.of("America/Bogota")).minusMinutes(1)
                .truncatedTo(ChronoUnit.SECONDS).toString();
        String visita = """
                {"id_operacion": "%s", "version_orden": %d, "ocurrida_en": "%s", "resultado": "REPARADA",
                 "evidencias": [
                  {"clave": "%s", "tipo": "INTERVENIDA", "sha256": "%s", "latitud": 3.4372, "longitud": -76.5225,
                   "tomada_en": "%s"},
                  {"clave": "%s", "tipo": "ENCENDIDA", "sha256": "%s", "latitud": 3.4372, "longitud": -76.5225,
                   "tomada_en": "%s"}]}
                """.formatted(operacion, parada.get("version_orden").asInt(), ahora,
                ReglasVisita.clavePendiente(operacion, TipoFoto.INTERVENIDA, SHA_INTERVENIDA), SHA_INTERVENIDA, ahora,
                ReglasVisita.clavePendiente(operacion, TipoFoto.ENCENDIDA, SHA_ENCENDIDA), SHA_ENCENDIDA, ahora);
        long visitaId = cuerpo(mvc.perform(conIdentidad(post("/ordenes/{id}/visitas", ordenId), tecnico, "TECNICO")
                        .header("Idempotency-Key", operacion.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(visita))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado_orden").value("EN_REVISION"))).get("visita_id").asLong();
        return new VisitaDePrueba(reporteId, ordenId, visitaId, tecnico);
    }

    /** ms-reportes pasó el reporte a REPARADO (saga 2, T3). */
    private void reporteReparado(VisitaDePrueba v) {
        publicar("ReporteReparado", v.reporteId(), """
                {"reporte_id": %d, "orden_id": %d, "visita_id": %d}""".formatted(v.reporteId(), v.ordenId(), v.visitaId()));
        consumidor.consumir();
    }

    private static String principal(long id, String radicado, double lat, double lon) {
        return """
                {"reporte_id": %d, "radicado": "%s", "tipo": "PRINCIPAL", "principal_id": null, "luminaria_id": %d,
                 "poste_codigo": "P-%d", "poste_ubicacion": {"lat": %s, "lon": %s},
                 "ubicacion": {"lat": %s, "lon": %s}, "zona_id": 1, "tipo_falla": "APAGADA", "prioridad": "ALTA",
                 "vence_en": null, "canal": "MOVIL", "reincidencia_de": null}
                """.formatted(id, radicado, id, id, lat, lon, lat, lon);
    }

    private static String cuadrilla(String nombre) {
        return "{\"nombre\": \"%s\", \"zona_id\": 1, \"base\": {\"lat\": 3.4400, \"lon\": -76.5250}}".formatted(nombre);
    }

    private String estadoDeLaOrden(long ordenId) {
        return jdbc.sql("SELECT estado FROM orden WHERE id = :id").param("id", ordenId).query(String.class).single();
    }

    private void publicar(String tipo, long entidadId, String payload) {
        String sobre = """
                {"event_id": "%s", "tipo": "%s", "version_esquema": 1, "entidad_id": %d, "version_entidad": 0,
                 "ocurrido_en": "2026-12-08T10:00:00-05:00", "registrado_en": "2026-12-08T10:00:00-05:00",
                 "actor_id": "prueba", "actor_rol": "SISTEMA", "correlation_id": "%s", "causation_id": null,
                 "payload": %s}
                """.formatted(UUID.randomUUID(), tipo, entidadId, UUID.randomUUID(), payload);
        redis.opsForStream().add(StreamRecords.string(Map.of("tipo", tipo, "sobre", sobre))
                .withStreamKey("eventos.reportes"));
        consumidor.consumir();
    }

    private long crearCuadrilla(String cuerpo) throws Exception {
        return cuerpo(mvc.perform(conIdentidad(post("/cuadrillas"), "adm-1", "ADMINISTRADOR")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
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
