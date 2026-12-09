package co.alumbrado.operaciones.aplicacion;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias.UrlSubida;
import co.alumbrado.operaciones.aplicacion.OperacionRepositorio.Orden;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.EstadoOrden;
import co.alumbrado.operaciones.dominio.ReglasVisita;
import co.alumbrado.operaciones.dominio.TipoFoto;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 13 (JS 3.2): firma una URL de subida por foto. La app sube cada foto directo a S3, en
 * pendientes/{id_operacion}/, antes de confirmar la visita. No publica eventos.
 */
@Service
public class PedirUrlsEvidencia {

    private final OrdenDelTecnico ordenDelTecnico;
    private final AlmacenEvidencias almacen;

    public PedirUrlsEvidencia(OrdenDelTecnico ordenDelTecnico, AlmacenEvidencias almacen) {
        this.ordenDelTecnico = ordenDelTecnico;
        this.almacen = almacen;
    }

    public record FotoPedida(TipoFoto tipo, String sha256) {
    }

    public record UrlFirmada(TipoFoto tipo, String clave, String url) {
    }

    public record Resultado(List<UrlFirmada> urls, Instant expiraEn) {
    }

    @Transactional
    public Resultado ejecutar(long ordenId, UUID idOperacion, Instant ocurridaEn, int versionOrden,
                              List<FotoPedida> fotos, Identidad identidad) {
        Orden orden = ordenDelTecnico.exigir(ordenId, versionOrden, ocurridaEn, identidad).orden();
        if (orden.estado() != EstadoOrden.ASIGNADA) {
            throw ErrorDeNegocio.conflicto("ESTADO_INCOMPATIBLE",
                    "Solo se suben fotos de una orden ASIGNADA.", orden.estado().name());
        }
        List<UrlSubida> firmadas = fotos.stream()
                .map(f -> almacen.firmarSubida(ReglasVisita.clavePendiente(idOperacion, f.tipo(), f.sha256()),
                        f.sha256()))
                .toList();
        List<UrlFirmada> urls = new ArrayList<>();
        for (int i = 0; i < fotos.size(); i++) {
            urls.add(new UrlFirmada(fotos.get(i).tipo(), firmadas.get(i).clave(), firmadas.get(i).url()));
        }
        Instant expiraEn = firmadas.stream().map(UrlSubida::expiraEn).min(Comparator.naturalOrder()).orElse(null);
        return new Resultado(urls, expiraEn);
    }
}
