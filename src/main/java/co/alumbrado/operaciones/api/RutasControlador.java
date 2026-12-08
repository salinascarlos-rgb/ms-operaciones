package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.aplicacion.AsignarRuta;
import co.alumbrado.operaciones.aplicacion.AsignarRuta.RutaAsignada;
import co.alumbrado.operaciones.aplicacion.Fechas;
import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.aplicacion.MoverOrden;
import co.alumbrado.operaciones.aplicacion.MoverOrden.OrdenMovida;
import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.aplicacion.RetirarOrden;
import co.alumbrado.operaciones.aplicacion.SugerirRuta;
import co.alumbrado.operaciones.aplicacion.SugerirRuta.Sugerencia;
import co.alumbrado.operaciones.dominio.CuadrillaCandidata;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Query 6 y Actions 7 a 10 (JS 4.2). */
@RestController
public class RutasControlador {

    private final SugerirRuta sugerirRuta;
    private final AsignarRuta asignarRuta;
    private final RetirarOrden retirarOrden;
    private final MoverOrden moverOrden;

    public RutasControlador(SugerirRuta sugerirRuta, AsignarRuta asignarRuta, RetirarOrden retirarOrden,
                            MoverOrden moverOrden) {
        this.sugerirRuta = sugerirRuta;
        this.asignarRuta = asignarRuta;
        this.retirarOrden = retirarOrden;
        this.moverOrden = moverOrden;
    }

    @GetMapping("/rutas/sugerencia")
    public List<Dtos.GrupoSugerido> sugerir(@RequestParam int zona, @RequestParam(required = false) LocalDate fecha,
                                            Identidad identidad) {
        Sugerencia s = sugerirRuta.ejecutar(zona, fecha, identidad);
        if (s.paradas().isEmpty()) {
            return List.of();
        }
        List<Dtos.ParadaSugerida> paradas = s.paradas().stream()
                .map(a -> new Dtos.ParadaSugerida(a.radicado(), a.prioridad(), Fechas.local(a.venceEn()),
                        a.cantidadReportes(), Dtos.Ubicacion.de(a.poste())))
                .toList();
        return List.of(new Dtos.GrupoSugerido(s.cuadrilla().map(CuadrillaCandidata::id).orElse(null),
                s.cuadrilla().map(CuadrillaCandidata::nombre).orElse(null), paradas));
    }

    @PostMapping("/rutas")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.RutaCreada asignar(@Valid @RequestBody Dtos.NuevaRuta r, Identidad identidad) {
        RutaAsignada ruta = asignarRuta.ejecutar(r.cuadrillaId(), r.fecha(), r.radicados(), identidad);
        return new Dtos.RutaCreada(ruta.rutaId(), ruta.cuadrillaId(), ruta.fecha(), ruta.ordenes().stream()
                .map(o -> new Dtos.OrdenRuta(o.ordenId(), o.radicado(), o.posicion(), o.estado()))
                .toList());
    }

    @PostMapping("/ordenes/{id}/retirar")
    public Dtos.OrdenEstado retirar(@PathVariable long id, Identidad identidad) {
        Orden orden = retirarOrden.ejecutar(id, identidad);
        return new Dtos.OrdenEstado(orden.id(), orden.estado());
    }

    @PostMapping("/ordenes/{id}/reasignar")
    public Dtos.OrdenMovida reasignar(@PathVariable long id, @Valid @RequestBody Dtos.Reasignacion r,
                                      Identidad identidad) {
        return aDto(moverOrden.reasignar(id, r.cuadrillaDestinoId(), r.rutaDestinoId(), r.fechaDestino(), identidad));
    }

    @PostMapping("/ordenes/{id}/reprogramar")
    public Dtos.OrdenMovida reprogramar(@PathVariable long id, @Valid @RequestBody Dtos.Reprogramacion r,
                                        Identidad identidad) {
        return aDto(moverOrden.reprogramar(id, r.rutaDestinoId(), identidad));
    }

    private static Dtos.OrdenMovida aDto(OrdenMovida o) {
        return new Dtos.OrdenMovida(o.ordenId(), o.cuadrillaId(), o.rutaId(), o.posicion(), o.estado());
    }
}
