package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.MotivoNoReparacion;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ResultadoVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Tablas visita y evidencia en db-operaciones. */
public interface VisitaRepositorio {

    /** Visita ya registrada con ese id_operacion (Idempotency-Key), si existe. */
    Optional<VisitaGuardada> buscarPorOperacion(UUID idOperacion);

    Optional<Long> idTecnico(String usuarioIdp);

    /** Ubicación del poste del reporte de la orden; vacío si todavía no se conoce. */
    Optional<Punto> posteDeLaOrden(long ordenId);

    long crear(NuevaVisita visita);

    void guardarEvidencia(long visitaId, EvidenciaGuardada evidencia);

    void marcarSuspension(long ordenId, MotivoNoReparacion motivo);

    record NuevaVisita(long ordenId, long tecnicoId, UUID idOperacion, ResultadoVisita resultado,
                       MotivoNoReparacion motivo, String observacion, List<String> alertas, Instant ocurridaEn) {
    }

    record EvidenciaGuardada(String clave, TipoFoto tipo, String sha256, Double latitud, Double longitud,
                             Instant tomadaEn) {
    }

    record VisitaGuardada(long id, long ordenId, ResultadoVisita resultado, List<String> alertas) {
    }
}
