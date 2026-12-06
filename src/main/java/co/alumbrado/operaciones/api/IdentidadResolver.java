package co.alumbrado.operaciones.api;

import co.alumbrado.operaciones.aplicacion.Identidad;
import co.alumbrado.operaciones.dominio.ErrorDeNegocio;
import co.alumbrado.operaciones.dominio.Rol;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Arma la Identidad desde las cabeceras que pone el BFF (ADR-0016). Este servicio no valida tokens: solo el BFF
 * es alcanzable desde fuera de la red de Docker.
 */
@Component
public class IdentidadResolver implements HandlerMethodArgumentResolver {

    public static final String USUARIO_ID = "X-Usuario-Id";
    public static final String USUARIO_ROL = "X-Usuario-Rol";
    public static final String CORRELATION_ID = "X-Correlation-Id";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return Identidad.class.equals(parameter.getParameterType());
    }

    @Override
    public Identidad resolveArgument(MethodParameter parameter, ModelAndViewContainer mav, NativeWebRequest request,
                                     WebDataBinderFactory binderFactory) {
        String usuario = vacioANulo(request.getHeader(USUARIO_ID));
        String rol = vacioANulo(request.getHeader(USUARIO_ROL));
        String correlacion = vacioANulo(request.getHeader(CORRELATION_ID));
        if (usuario == null && rol == null) {
            return Identidad.anonima(correlacion);
        }
        if (usuario == null || rol == null) {
            throw ErrorDeNegocio.noAutorizado("IDENTIDAD_AUSENTE",
                    "Faltan las cabeceras " + USUARIO_ID + " y " + USUARIO_ROL + " juntas.");
        }
        try {
            return new Identidad(usuario, Rol.valueOf(rol), correlacion, null);
        } catch (IllegalArgumentException e) {
            throw ErrorDeNegocio.noAutorizado("ROL_NO_AUTORIZADO", "Rol desconocido: " + rol);
        }
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
