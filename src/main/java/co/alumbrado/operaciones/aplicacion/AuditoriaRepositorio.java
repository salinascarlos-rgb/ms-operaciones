package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.dominio.ReglasAuditoria.EstadoVisita;
import co.alumbrado.operaciones.dominio.ResultadoAuditoria;
import co.alumbrado.operaciones.dominio.TipoFoto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Cola del auditor y dictámenes (tablas visita, evidencia y auditoria). */
public interface AuditoriaRepositorio {

    /** Bloquea la visita hasta el fin de la transacción (dos auditores a la vez). */
    Optional<VisitaParaAuditar> bloquearVisita(long visitaId);

    /** Llegó ReporteReparado: la visita entra a la cola del auditor. */
    void habilitar(long visitaId);

    /** Llegó ReparacionNoAplicada: la visita nunca se audita, pero su evidencia se conserva. */
    void dejarSinEfecto(long visitaId);

    void registrarDictamen(long visitaId, String auditorId, ResultadoAuditoria resultado, String observacion);

    /** Visitas REPARADAS habilitadas y sin dictamen; primero las que tienen alertas. */
    List<Pendiente> pendientes();

    List<FotoGuardada> fotos(long visitaId);

    void anotarObservacion(long ordenId, String observacion);

    /** Pone la orden en la posición 1 de la ruta y corre las demás paradas vigentes un puesto. */
    void ponerDePrimera(long rutaId, long ordenId);

    record VisitaParaAuditar(long id, long ordenId, EstadoVisita estado) {
    }

    record Pendiente(long visitaId, long ordenId, String posteCodigo, Instant ocurridaEn, List<String> alertas) {
    }

    record FotoGuardada(TipoFoto tipo, String clave) {
    }
}
