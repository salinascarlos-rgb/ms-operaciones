package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.Prioridad;
import co.alumbrado.operaciones.dominio.Punto;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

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
}
