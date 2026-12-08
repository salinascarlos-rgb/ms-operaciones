package co.alumbrado.operaciones.infraestructura.s3;

import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Cliente de S3. En desarrollo apunta a SeaweedFS; en AWS basta cambiar las variables de entorno (guía 5). */
@Configuration
@EnableConfigurationProperties(PropiedadesS3.class)
public class ConfiguracionS3 {

    @Bean
    S3Client s3Client(PropiedadesS3 p) {
        return S3Client.builder()
                .endpointOverride(URI.create(p.endpoint()))
                .region(Region.of(p.region()))
                .credentialsProvider(credenciales(p))
                .forcePathStyle(true)
                .build();
    }

    @Bean
    S3Presigner s3Presigner(PropiedadesS3 p) {
        return S3Presigner.builder()
                .endpointOverride(URI.create(p.endpointPublico()))
                .region(Region.of(p.region()))
                .credentialsProvider(credenciales(p))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    private static StaticCredentialsProvider credenciales(PropiedadesS3 p) {
        return StaticCredentialsProvider.create(AwsBasicCredentials.create(p.accessKey(), p.secretKey()));
    }
}
