package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.aplicacion.AdministrarCuadrillas;
import co.alumbrado.operaciones.aplicacion.AdministrarCuadrillas.CuadrillaConMiembros;
import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.dominio.ReglasMembresia.Miembro;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Action 19 y GET /cuadrillas (JS 6.1). */
@RestController
public class CuadrillasControlador {

    private final AdministrarCuadrillas cuadrillas;

    public CuadrillasControlador(AdministrarCuadrillas cuadrillas) {
        this.cuadrillas = cuadrillas;
    }

    @GetMapping("/cuadrillas")
    public List<Dtos.CuadrillaResultado> listar(@RequestParam(required = false) LocalDate fecha, Identidad identidad) {
        return cuadrillas.listar(fecha, identidad).stream().map(CuadrillasControlador::aDto).toList();
    }

    @PostMapping("/cuadrillas")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.CuadrillaResultado crear(@Valid @RequestBody Dtos.Cuadrilla c, Identidad identidad) {
        return aDto(cuadrillas.crear(c.nombre(), c.zonaId(), c.base().aPunto(), identidad));
    }

    @PutMapping("/cuadrillas/{id}")
    public Dtos.CuadrillaResultado actualizar(@PathVariable long id, @Valid @RequestBody Dtos.Cuadrilla c,
                                              Identidad identidad) {
        return aDto(cuadrillas.actualizar(id, c.nombre(), c.zonaId(), c.base().aPunto(), identidad));
    }

    @PutMapping("/cuadrillas/{id}/miembros")
    public Dtos.CuadrillaResultado miembros(@PathVariable long id, @Valid @RequestBody Dtos.Miembros m,
                                            Identidad identidad) {
        List<Miembro> miembros = m.miembros().stream()
                .map(x -> new Miembro(x.usuarioIdp(), x.nombre(), Boolean.TRUE.equals(x.esResponsable())))
                .toList();
        return aDto(cuadrillas.reemplazarMiembros(id, m.fecha(), miembros, identidad));
    }

    private static Dtos.CuadrillaResultado aDto(CuadrillaConMiembros c) {
        return new Dtos.CuadrillaResultado(c.cuadrilla().id(), c.cuadrilla().nombre(), c.cuadrilla().zonaId(),
                Dtos.Ubicacion.de(c.cuadrilla().base()), c.cuadrilla().activa(), c.fecha(),
                c.miembros().stream()
                        .map(m -> new Dtos.MiembroCuadrilla(m.usuarioIdp(), m.nombre(), m.esResponsable()))
                        .toList());
    }
}
