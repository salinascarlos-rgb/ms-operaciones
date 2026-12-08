package co.alumbrado.operaciones.infraestructura.s3;

import co.alumbrado.operaciones.aplicacion.AlmacenEvidencias;
import co.alumbrado.operaciones.dominio.ReglasVisita;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * Evidencia de las visitas en el bucket alumbrado-evidencias: pendientes/{id_operacion}/ mientras la visita no se
 * confirma (la regla de ciclo de vida lo borra a los 7 días) y evidencias/{id_operacion}/ después (2 años).
 */
@Component
public class S3AlmacenEvidencias implements AlmacenEvidencias {

    static final String TIPO_CONTENIDO = "image/jpeg";
    static final String METADATO_HASH = "sha256";
    /** El técnico puede subir varias fotos con poca señal: la URL dura más que la de la foto del ciudadano. */
    static final Duration VIGENCIA_URL = Duration.ofMinutes(15);
    /** El auditor ve la foto apenas abre la cola (Query 8). */
    static final Duration VIGENCIA_LECTURA = Duration.ofMinutes(5);

    private final S3Client s3;
    private final S3Presigner firmador;
    private final String bucket;

    public S3AlmacenEvidencias(S3Client s3, S3Presigner firmador, PropiedadesS3 propiedades) {
        this.s3 = s3;
        this.firmador = firmador;
        this.bucket = propiedades.bucket();
    }

    @Override
    public UrlSubida firmarSubida(String clave, String sha256) {
        PutObjectRequest subida = PutObjectRequest.builder()
                .bucket(bucket)
                .key(clave)
                .contentType(TIPO_CONTENIDO)
                .metadata(Map.of(METADATO_HASH, sha256.toLowerCase()))
                .build();
        PresignedPutObjectRequest firmada = firmador.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(VIGENCIA_URL)
                .putObjectRequest(subida)
                .build());
        return new UrlSubida(clave, firmada.url().toString(), firmada.expiration());
    }

    @Override
    public String firmarLectura(String clave) {
        return firmador.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(VIGENCIA_LECTURA)
                        .getObjectRequest(GetObjectRequest.builder().bucket(bucket).key(clave).build())
                        .build())
                .url().toString();
    }

    @Override
    public Verificacion verificar(String clave, String sha256) {
        HeadObjectResponse objeto;
        try {
            objeto = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(clave).build());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Verificacion.NO_EXISTE;
            }
            throw e;
        }
        String declarado = objeto.metadata().get(METADATO_HASH);
        return sha256.equalsIgnoreCase(declarado) ? Verificacion.OK : Verificacion.HASH_DISTINTO;
    }

    @Override
    public String confirmar(String clavePendiente) {
        String definitiva = ReglasVisita.claveDefinitiva(clavePendiente);
        s3.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucket).sourceKey(clavePendiente)
                .destinationBucket(bucket).destinationKey(definitiva)
                .build());
        return definitiva;
    }

    @Override
    public boolean disponible() {
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
            return true;
        } catch (SdkException e) {
            return false;
        }
    }
}
