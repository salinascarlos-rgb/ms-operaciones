package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.aplicacion.Fechas;
import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.aplicacion.PedirUrlsEvidencia;
import co.alumbrado.operaciones.aplicacion.RegistrarVisita;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Actions 13 y 14: fotos y visita del técnico (JS 3.2). */
@RestController
public class VisitasControlador {

    private final PedirUrlsEvidencia pedirUrls;
    private final RegistrarVisita registrarVisita;

    public VisitasControlador(PedirUrlsEvidencia pedirUrls, RegistrarVisita registrarVisita) {
        this.pedirUrls = pedirUrls;
        this.registrarVisita = registrarVisita;
    }

    @PostMapping("/ordenes/{id}/evidencias/urls")
    public Dtos.UrlsEvidencia urls(@PathVariable long id, @Valid @RequestBody Dtos.SolicitudUrlsEvidencia s,
                                   Identidad identidad) {
        PedirUrlsEvidencia.Resultado r = pedirUrls.ejecutar(id, s.idOperacion(), s.ocurridaEn().toInstant(),
                s.versionOrden(), s.fotos().stream()
                        .map(f -> new PedirUrlsEvidencia.FotoPedida(f.tipo(), f.sha256()))
                        .toList(),
                identidad);
        return new Dtos.UrlsEvidencia(r.urls().stream()
                .map(u -> new Dtos.UrlEvidencia(u.tipo(), u.clave(), u.url()))
                .toList(), Fechas.local(r.expiraEn()));
    }

    @PostMapping("/ordenes/{id}/visitas")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.VisitaRegistrada registrar(@PathVariable long id, @RequestHeader("Idempotency-Key") UUID clave,
                                           @Valid @RequestBody Dtos.Visita v, Identidad identidad) {
        if (!clave.equals(v.idOperacion())) {
            throw ErrorDeNegocio.datosInvalidos("IDEMPOTENCY_KEY_DISTINTA",
                    "La cabecera Idempotency-Key debe ser igual al id_operacion de la visita.", clave.toString());
        }
        List<RegistrarVisita.Foto> fotos = v.evidencias() == null ? List.of() : v.evidencias().stream()
                .map(e -> new RegistrarVisita.Foto(e.clave(), e.tipo(), e.sha256(), e.latitud(), e.longitud(),
                        e.tomadaEn().toInstant()))
                .toList();
        RegistrarVisita.VisitaRegistrada r = registrarVisita.ejecutar(new RegistrarVisita.Comando(id, v.idOperacion(),
                v.versionOrden(), v.ocurridaEn().toInstant(), v.resultado(), v.motivoNoReparacion(), v.observaciones(),
                fotos), identidad);
        return new Dtos.VisitaRegistrada(r.visitaId(), r.resultado(), r.estadoOrden(), r.alertas());
    }
}
