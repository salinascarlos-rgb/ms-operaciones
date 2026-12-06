package co.alumbrado.operaciones.aplicacion;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Las fechas se muestran con la hora de Colombia, por ejemplo 2026-11-19T22:14:03-05:00. */
public final class Fechas {

    public static final ZoneId ZONA = ZoneId.of("America/Bogota");

    private Fechas() {
    }

    public static OffsetDateTime local(Instant instante) {
        return instante == null ? null : instante.atZone(ZONA).toOffsetDateTime();
    }

    public static String iso(Instant instante) {
        return instante == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(local(instante));
    }
}
