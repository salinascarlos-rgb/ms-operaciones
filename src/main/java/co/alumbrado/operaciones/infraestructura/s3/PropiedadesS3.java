package co.alumbrado.operaciones.infraestructura.s3;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param endpoint        dirección de S3 dentro de la red de Docker (verificar y copiar objetos)
 * @param endpointPublico dirección que usa el teléfono del técnico (firmar URLs)
 */
@ConfigurationProperties(prefix = "s3")
public record PropiedadesS3(String endpoint, String endpointPublico, String region, String accessKey,
                            String secretKey, String bucket) {
}
