package co.alumbrado.operaciones.dominio;

/**
 * Regla del negocio que impide la operación. La capa API la traduce al formato común {codigo, mensaje, detalle}
 * (ADR-0016) con el código HTTP que corresponde a su tipo.
 */
public class ErrorDeNegocio extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Tipo {
        DATOS_INVALIDOS,   // 400
        NO_AUTORIZADO,     // 403
        NO_ENCONTRADO,     // 404
        CONFLICTO,         // 409
        EVIDENCIA_INVALIDA // 422: falta una foto en S3 o su hash no coincide
    }

    private final Tipo tipo;
    private final String codigo;
    private final String detalle;

    public ErrorDeNegocio(Tipo tipo, String codigo, String mensaje, String detalle) {
        super(mensaje);
        this.tipo = tipo;
        this.codigo = codigo;
        this.detalle = detalle;
    }

    public static ErrorDeNegocio datosInvalidos(String codigo, String mensaje, String detalle) {
        return new ErrorDeNegocio(Tipo.DATOS_INVALIDOS, codigo, mensaje, detalle);
    }

    public static ErrorDeNegocio noAutorizado(String codigo, String mensaje) {
        return new ErrorDeNegocio(Tipo.NO_AUTORIZADO, codigo, mensaje, null);
    }

    public static ErrorDeNegocio noEncontrado(String codigo, String mensaje) {
        return new ErrorDeNegocio(Tipo.NO_ENCONTRADO, codigo, mensaje, null);
    }

    public static ErrorDeNegocio conflicto(String codigo, String mensaje, String detalle) {
        return new ErrorDeNegocio(Tipo.CONFLICTO, codigo, mensaje, detalle);
    }

    public static ErrorDeNegocio evidenciaInvalida(String codigo, String mensaje, String detalle) {
        return new ErrorDeNegocio(Tipo.EVIDENCIA_INVALIDA, codigo, mensaje, detalle);
    }

    public Tipo tipo() {
        return tipo;
    }

    public String codigo() {
        return codigo;
    }

    public String detalle() {
        return detalle;
    }
}
