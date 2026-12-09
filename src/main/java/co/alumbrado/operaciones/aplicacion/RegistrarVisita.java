package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias.Verificacion;
import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.aplicacion.VisitaRepositorio.EvidenciaGuardada;
import co.alumbrado.operaciones.aplicacion.VisitaRepositorio.NuevaVisita;
import co.alumbrado.operaciones.aplicacion.VisitaRepositorio.VisitaGuardada;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.MotivoNoReparacion;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ReglasVisita;
import co.alumbrado.operaciones.dominio.ResultadoVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 14 (JS 3.2): el técnico confirma la visita. REPARADA verifica las fotos en S3, las copia a evidencias/ y
 * deja la orden EN_REVISION (publica ReparacionRegistrada). NO_REPARADA guarda el motivo y deja la orden SUSPENDIDA
 * (publica VisitaSinReparacion). La Idempotency-Key es el id_operacion: si la app reintenta, recibe la misma visita.
 * Si la visita es de la cuadrilla anterior a una reasignación y ocurrió antes del traslado, se acepta y se retira la
 * parada de la cuadrilla nueva (saga 5).
 */
@Service
public class RegistrarVisita {

    static final String RETIRO_YA_ATENDIDA = "YA_ATENDIDA";

    private final OrdenDelTecnico ordenDelTecnico;
    private final OperacionRepositorio operaciones;
    private final VisitaRepositorio visitas;
    private final AlmacenEvidencias almacen;
    private final RegistroEventos eventos;

    public RegistrarVisita(OrdenDelTecnico ordenDelTecnico, OperacionRepositorio operaciones, VisitaRepositorio visitas,
                           AlmacenEvidencias almacen, RegistroEventos eventos) {
        this.ordenDelTecnico = ordenDelTecnico;
        this.operaciones = operaciones;
        this.visitas = visitas;
        this.almacen = almacen;
        this.eventos = eventos;
    }

    public record Comando(long ordenId, UUID idOperacion, int versionOrden, Instant ocurridaEn,
                          ResultadoVisita resultado, MotivoNoReparacion motivo, String observacion,
                          List<Foto> evidencias) {
    }

    public record Foto(String clave, TipoFoto tipo, String sha256, Double latitud, Double longitud, Instant tomadaEn) {

        Punto ubicacion() {
            return latitud == null || longitud == null ? null : new Punto(latitud, longitud);
        }
    }

    public record VisitaRegistrada(long visitaId, ResultadoVisita resultado, EstadoOrden estadoOrden,
                                   List<String> alertas) {
    }

    @Transactional
    public VisitaRegistrada ejecutar(Comando c, Identidad identidad) {
        Optional<VisitaGuardada> anterior = visitas.buscarPorOperacion(c.idOperacion());
        if (anterior.isPresent()) {
            return repetida(anterior.get(), c.ordenId());
        }
        List<Foto> fotos = c.evidencias() == null ? List.of() : c.evidencias();
        ReglasVisita.validar(c.resultado(), c.motivo(), fotos.stream().map(Foto::tipo).toList());
        for (Foto f : fotos) {
            ReglasVisita.exigirClave(f.clave(), c.idOperacion(), f.tipo(), f.sha256());
        }

        OrdenDelTecnico.OrdenVisitada visitada = ordenDelTecnico.exigir(c.ordenId(), c.versionOrden(),
                c.ocurridaEn(), identidad);
        Orden orden = visitada.orden();
        EstadoOrden nuevo = c.resultado().estadoResultante();
        orden.estado().exigirTransicion(nuevo);
        long tecnicoId = visitas.idTecnico(identidad.usuarioId()).orElseThrow(() ->
                ErrorDeNegocio.conflicto("TECNICO_DESCONOCIDO", "El técnico no está registrado.", identidad.usuarioId()));

        // Primero se revisan todas las fotos: si falta una, no se copia ninguna y la app conserva su cola.
        for (Foto f : fotos) {
            Verificacion v = almacen.verificar(f.clave(), f.sha256());
            if (v != Verificacion.OK) {
                throw ErrorDeNegocio.evidenciaInvalida(v == Verificacion.NO_EXISTE ? "FOTO_NO_SUBIDA" : "HASH_DISTINTO",
                        v == Verificacion.NO_EXISTE
                                ? "Una foto no está en el almacenamiento. Súbala otra vez con su URL."
                                : "El hash de una foto no coincide con el que se envió.",
                        f.clave());
            }
        }
        List<String> alertas = ReglasVisita.alertas(visitas.posteDeLaOrden(orden.id()).orElse(null),
                fotos.stream().map(f -> new ReglasVisita.Foto(f.tipo(), f.ubicacion())).toList());

        long visitaId = visitas.crear(new NuevaVisita(orden.id(), tecnicoId, c.idOperacion(), c.resultado(),
                c.motivo(), c.observacion(), alertas, c.ocurridaEn()));
        List<String> claves = new ArrayList<>();
        for (Foto f : fotos) {
            String definitiva = almacen.confirmar(f.clave());
            claves.add(definitiva);
            visitas.guardarEvidencia(visitaId, new EvidenciaGuardada(definitiva, f.tipo(), f.sha256().toLowerCase(),
                    f.latitud(), f.longitud(), f.tomadaEn()));
        }

        int version = operaciones.cambiarEstado(orden.id(), nuevo, null, orden.version());
        if (c.motivo() != null) {
            visitas.marcarSuspension(orden.id(), c.motivo());
        }
        if (visitada.asignacionAnterior()) {
            // Saga 5: la cuadrilla anterior ya la atendió; la nueva no debe ir.
            for (long rutaId : operaciones.retirarParadas(orden.id(), RETIRO_YA_ATENDIDA)) {
                operaciones.compactarPosiciones(rutaId);
            }
        }
        operaciones.registrarHistorial(orden.id(), orden.estado(), nuevo,
                c.motivo() != null ? c.motivo().name() : "VISITA_" + visitaId, identidad, c.ocurridaEn());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orden_id", orden.id());
        payload.put("reporte_id", orden.reporteId());
        payload.put("visita_id", visitaId);
        if (c.resultado() == ResultadoVisita.REPARADA) {
            payload.put("tecnico_id", identidad.usuarioId());
            payload.put("claves_evidencia", claves);
            payload.put("alertas", alertas);
            eventos.registrar("ReparacionRegistrada", orden.id(), version, c.ocurridaEn(), identidad, payload);
        } else {
            payload.put("motivo", c.motivo().name());
            eventos.registrar("VisitaSinReparacion", orden.id(), version, c.ocurridaEn(), identidad, payload);
        }
        return new VisitaRegistrada(visitaId, c.resultado(), nuevo, alertas);
    }

    /** La misma confirmación repetida devuelve la visita guardada; la misma clave en otra orden es un error de la app. */
    private static VisitaRegistrada repetida(VisitaGuardada v, long ordenId) {
        if (v.ordenId() != ordenId) {
            throw ErrorDeNegocio.conflicto("OPERACION_DE_OTRA_ORDEN",
                    "Ese id_operacion ya se usó en otra orden.", String.valueOf(v.ordenId()));
        }
        return new VisitaRegistrada(v.id(), v.resultado(), v.resultado().estadoResultante(), v.alertas());
    }
}
