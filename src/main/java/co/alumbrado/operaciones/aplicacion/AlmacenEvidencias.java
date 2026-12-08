package co.alumbrado.operaciones.aplicacion;

import java.time.Instant;

/** Fotos de la evidencia en S3. En la base solo queda la clave del objeto, nunca la URL firmada (ADR-0001). */
public interface AlmacenEvidencias {

    /**
     * Firma una URL de subida para la clave. La app debe subir la foto con PUT, enviando las cabeceras
     * Content-Type: image/jpeg y x-amz-meta-sha256 con el hash que pidió; si no coinciden, S3 rechaza la firma.
     */
    UrlSubida firmarSubida(String clave, String sha256);

    /** URL de lectura válida 5 minutos, para que el auditor vea la foto sin que el bucket sea público. */
    String firmarLectura(String clave);

    /** Revisa que el objeto exista y que su hash declarado sea el esperado. */
    Verificacion verificar(String clave, String sha256);

    /** Copia la foto de pendientes/ a evidencias/ y devuelve la clave definitiva. Repetirla no hace daño. */
    String confirmar(String clavePendiente);

    boolean disponible();

    record UrlSubida(String clave, String url, Instant expiraEn) {
    }

    enum Verificacion {
        OK,
        NO_EXISTE,
        HASH_DISTINTO
    }
}
