package co.alumbrado.operaciones;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** ms-operaciones: cuadrillas, rutas, órdenes, jornadas, visitas y auditoría. */
@SpringBootApplication
@EnableScheduling
public class OperacionesApplication {

    public static void main(String[] args) {
        SpringApplication.run(OperacionesApplication.class, args);
    }
}
