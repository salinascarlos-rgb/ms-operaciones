package co.alumbrado.operaciones.infraestructura.eventos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Ejecuta el publicador del outbox cada segundo. Se apaga con eventos.publicador.activo=false (pruebas). */
@Component
@ConditionalOnProperty(name = "eventos.publicador.activo", havingValue = "true", matchIfMissing = true)
public class ProgramadorPublicador {

    private static final Logger log = LoggerFactory.getLogger(ProgramadorPublicador.class);

    private final PublicadorOutbox publicador;

    public ProgramadorPublicador(PublicadorOutbox publicador) {
        this.publicador = publicador;
    }

    @Scheduled(fixedDelayString = "${eventos.publicador.intervalo-ms:1000}")
    public void publicar() {
        try {
            publicador.publicarPendientes();
        } catch (RuntimeException e) {
            // Redis caído: los eventos siguen en la tabla y salen en el próximo intento.
            log.warn("No se pudieron publicar los eventos pendientes: {}", e.getMessage());
        }
    }
}
