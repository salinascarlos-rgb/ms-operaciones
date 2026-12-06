package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.aplicacion.Fechas;
import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.aplicacion.Jornadas;
import co.alumbrado.operaciones.aplicacion.Jornadas.JornadaDelTecnico;
import co.alumbrado.operaciones.aplicacion.Jornadas.ResultadoJornada;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Query 7 y Actions 11 y 12: la jornada del técnico (JS 3.1). */
@RestController
public class JornadaControlador {

    private final Jornadas jornadas;

    public JornadaControlador(Jornadas jornadas) {
        this.jornadas = jornadas;
    }

    @GetMapping("/jornada")
    public Dtos.Jornada consultar(Identidad identidad) {
        JornadaDelTecnico j = jornadas.consultar(identidad);
        return new Dtos.Jornada(j.jornada().id(), j.fecha(), j.cuadrillaId(), j.rutaId(),
                Fechas.local(j.jornada().iniciadaEn()), Fechas.local(j.jornada().finalizadaEn()),
                j.paradas().stream()
                        .map(p -> new Dtos.Parada(p.posicion(), p.ordenId(), p.versionOrden(), p.radicado(),
                                Dtos.Ubicacion.de(p.ubicacion()), p.prioridad(), p.observacionAuditor()))
                        .toList());
    }

    @PostMapping("/jornada/iniciar")
    public Dtos.JornadaResultado iniciar(Identidad identidad) {
        return aDto(jornadas.iniciar(identidad));
    }

    @PostMapping("/jornada/finalizar")
    public Dtos.JornadaResultado finalizar(Identidad identidad) {
        return aDto(jornadas.finalizar(identidad));
    }

    private static Dtos.JornadaResultado aDto(ResultadoJornada r) {
        return new Dtos.JornadaResultado(r.jornadaId(), r.cuadrillaId(), r.fecha(), Fechas.local(r.iniciadaEn()),
                Fechas.local(r.finalizadaEn()), r.trasladadas().stream()
                .map(t -> new Dtos.OrdenTrasladada(t.ordenId(), t.rutaOrigenId(), t.rutaDestinoId(), t.posicion()))
                .toList());
    }
}
