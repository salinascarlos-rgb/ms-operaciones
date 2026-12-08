package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.aplicacion.Auditar;
import co.alumbrado.operaciones.aplicacion.Fechas;
import co.alumbrado.operaciones.aplicacion.Identidad;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Query 8 y Actions 15 y 16: la cola y el dictamen del auditor (JS 5.1 y 5.2). */
@RestController
public class AuditoriaControlador {

    private final Auditar auditar;

    public AuditoriaControlador(Auditar auditar) {
        this.auditar = auditar;
    }

    @GetMapping("/auditoria/pendientes")
    public List<Dtos.VisitaPendiente> pendientes(Identidad identidad) {
        return auditar.pendientes(identidad).stream()
                .map(v -> new Dtos.VisitaPendiente(v.visitaId(), v.ordenId(), v.posteCodigo(),
                        Fechas.local(v.ocurridaEn()), v.alertas(), v.fotos().stream()
                        .map(f -> new Dtos.FotoLectura(f.tipo(), f.urlLectura()))
                        .toList()))
                .toList();
    }

    @PostMapping("/auditoria/{visitaId}/aprobar")
    public Dtos.Dictamen aprobar(@PathVariable long visitaId, Identidad identidad) {
        return aDto(auditar.aprobar(visitaId, identidad));
    }

    @PostMapping("/auditoria/{visitaId}/rechazar")
    public Dtos.Dictamen rechazar(@PathVariable long visitaId, @Valid @RequestBody Dtos.Rechazo r,
                                  Identidad identidad) {
        return aDto(auditar.rechazar(visitaId, r.observacion(), identidad));
    }

    private static Dtos.Dictamen aDto(Auditar.Dictamen d) {
        return new Dtos.Dictamen(d.visitaId(), d.dictamen(), d.observacion(), d.estadoOrden());
    }
}
