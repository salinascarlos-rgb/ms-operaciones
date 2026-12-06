package co.alumbrado.operaciones.dominio;

/** Punto geográfico (WGS84). */
public record Punto(double lat, double lon) {

    private static final double RADIO_TIERRA_M = 6_371_000;

    public Punto {
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Coordenadas fuera de rango.", lat + "," + lon);
        }
    }

    /** Distancia en metros (fórmula del haversine). Basta para ordenar paradas dentro de una ciudad. */
    public double distanciaA(Punto otro) {
        double dLat = Math.toRadians(otro.lat - lat);
        double dLon = Math.toRadians(otro.lon - lon);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(otro.lat))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * RADIO_TIERRA_M * Math.asin(Math.sqrt(a));
    }

    public static Punto centro(java.util.Collection<Punto> puntos) {
        if (puntos.isEmpty()) {
            throw new IllegalArgumentException("sin puntos");
        }
        double lat = puntos.stream().mapToDouble(Punto::lat).average().orElseThrow();
        double lon = puntos.stream().mapToDouble(Punto::lon).average().orElseThrow();
        return new Punto(lat, lon);
    }
}
