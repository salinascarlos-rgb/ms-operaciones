package co.alumbrado.operaciones.infraestructura.config;

import co.alumbrado.operaciones.aplicacion.Fechas;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ConfiguracionGeneral {

    /** Un reloj inyectable permite probar las reglas de fechas (jornada de hoy, traslado al día siguiente). */
    @Bean
    Clock reloj() {
        return Clock.system(Fechas.ZONA);
    }
}
