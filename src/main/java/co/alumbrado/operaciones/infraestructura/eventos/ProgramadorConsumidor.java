package co.alumbrado.operaciones.infraestructura.eventos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Revisa el stream eventos.reportes cada medio segundo. Se apaga con eventos.consumo.activo=false (pruebas). */
@Component
@ConditionalOnProperty(name = "eventos.consumo.activo", havingValue = "true", matchIfMissing = true)
public class ProgramadorConsumidor {

    private static final Logger log = LoggerFactory.getLogger(ProgramadorConsumidor.class);

    private final ConsumidorEventosReportes consumidor;

    public ProgramadorConsumidor(ConsumidorEventosReportes consumidor) {
        this.consumidor = consumidor;
    }

    @Scheduled(fixedDelayString = "${eventos.consumo.intervalo-ms:500}")
    public void consumir() {
        try {
            consumidor.consumir();
        } catch (RuntimeException e) {
            // Redis caído: el grupo recuerda la posición y se retoma en la siguiente vuelta.
            log.warn("No se pudo leer {}: {}", "eventos.reportes", e.getMessage());
        }
    }
}
