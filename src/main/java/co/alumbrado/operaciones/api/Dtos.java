package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.MotivoNoReparacion;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ResultadoAuditoria;
import co.alumbrado.operaciones.dominio.ResultadoVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Cuerpos de petición y respuesta, iguales a los esquemas de docs/api.yml (JSON en snake_case). */
public final class Dtos {

    private Dtos() {
    }

    public record Ubicacion(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon) {

        static Ubicacion de(Punto p) {
            return p == null ? null : new Ubicacion(p.lat(), p.lon());
        }

        Punto aPunto() {
            return new Punto(lat, lon);
        }
    }

    // ---------- Cuadrillas ----------

    public record Cuadrilla(@NotBlank @Size(max = 60) String nombre, @NotNull Integer zonaId,
                            @NotNull @Valid Ubicacion base) {
    }

    public record MiembroCuadrilla(@NotBlank String usuarioIdp, @NotBlank @Size(max = 100) String nombre,
                                   Boolean esResponsable) {
    }

    public record Miembros(@NotNull LocalDate fecha, @NotEmpty List<@Valid MiembroCuadrilla> miembros) {
    }

    public record CuadrillaResultado(long id, String nombre, int zonaId, Ubicacion base, boolean activa,
                                     LocalDate fecha, List<MiembroCuadrilla> miembros) {
    }

    // ---------- Rutas ----------

    public record NuevaRuta(@NotNull Long cuadrillaId, @NotNull LocalDate fecha,
                            @NotEmpty @Size(max = 50) List<@NotBlank String> radicados) {
    }

    public record OrdenRuta(long ordenId, String radicado, int posicion, EstadoOrden estado) {
    }

    public record RutaCreada(long rutaId, long cuadrillaId, LocalDate fecha, List<OrdenRuta> ordenes) {
    }

    public record ParadaSugerida(String radicado, Prioridad prioridad, OffsetDateTime venceEn, int cantidadReportes,
                                 Ubicacion ubicacion) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record GrupoSugerido(Long cuadrillaId, String cuadrillaNombre, List<ParadaSugerida> paradas) {
    }

    public record OrdenEstado(long ordenId, EstadoOrden estado) {
    }

    // ---------- Jornada ----------

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Parada(int posicion, long ordenId, int versionOrden, String radicado, Ubicacion ubicacion,
                         Prioridad prioridad, String observacionAuditor) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Jornada(Long jornadaId, LocalDate fecha, long cuadrillaId, long rutaId, OffsetDateTime iniciadaEn,
                          OffsetDateTime finalizadaEn, List<Parada> paradas) {
    }

    public record OrdenTrasladada(long ordenId, long rutaOrigenId, long rutaDestinoId, int posicion) {
    }

    public record JornadaResultado(long jornadaId, long cuadrillaId, LocalDate fecha, OffsetDateTime iniciadaEn,
                                   OffsetDateTime finalizadaEn, List<OrdenTrasladada> ordenesTrasladadas) {
    }

    // ---------- Evidencias y visitas ----------

    private static final String SHA256 = "^[a-fA-F0-9]{64}$";

    public record FotoSolicitada(@NotNull TipoFoto tipo, @NotNull @Pattern(regexp = SHA256) String sha256) {
    }

    public record SolicitudUrlsEvidencia(@NotNull UUID idOperacion, @NotNull OffsetDateTime ocurridaEn,
                                         @NotNull Integer versionOrden,
                                         @NotEmpty @Size(max = 10) List<@Valid FotoSolicitada> fotos) {
    }

    public record UrlEvidencia(TipoFoto tipo, String clave, String urlSubida) {
    }

    public record UrlsEvidencia(List<UrlEvidencia> urls, OffsetDateTime expiraEn) {
    }

    public record Evidencia(@NotBlank @Size(max = 200) String clave, @NotNull TipoFoto tipo,
                            @NotNull @Pattern(regexp = SHA256) String sha256,
                            @DecimalMin("-90") @DecimalMax("90") Double latitud,
                            @DecimalMin("-180") @DecimalMax("180") Double longitud,
                            @NotNull OffsetDateTime tomadaEn) {
    }

    public record Visita(@NotNull UUID idOperacion, @NotNull Integer versionOrden, @NotNull OffsetDateTime ocurridaEn,
                         @NotNull ResultadoVisita resultado, MotivoNoReparacion motivoNoReparacion,
                         @Size(max = 500) String observaciones, @Size(max = 10) List<@Valid Evidencia> evidencias) {
    }

    public record VisitaRegistrada(long visitaId, ResultadoVisita resultado, EstadoOrden estadoOrden,
                                   List<String> alertas) {
    }

    // ---------- Auditoría ----------

    public record FotoLectura(TipoFoto tipo, String urlLectura) {
    }

    public record VisitaPendiente(long visitaId, long ordenId, String posteCodigo, OffsetDateTime ocurridaEn,
                                  List<String> alertas, List<FotoLectura> fotos) {
    }

    public record Rechazo(@NotBlank @Size(max = 500) String observacion) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Dictamen(long visitaId, ResultadoAuditoria dictamen, String observacion, EstadoOrden estadoOrden) {
    }

    // ---------- Reasignar y reprogramar ----------

    public record Reasignacion(@NotNull Long cuadrillaDestinoId, Long rutaDestinoId, LocalDate fechaDestino) {
    }

    public record Reprogramacion(@NotNull Long rutaDestinoId) {
    }

    public record OrdenMovida(long ordenId, long cuadrillaId, long rutaId, int posicion, EstadoOrden estado) {
    }
}
