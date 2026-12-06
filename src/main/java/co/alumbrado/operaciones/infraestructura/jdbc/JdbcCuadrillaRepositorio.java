package co.alumbrado.operaciones.infraestructura.jdbc;

import co.alumbrado.operaciones.aplicacion.CuadrillaRepositorio;
import co.alumbrado.operaciones.dominio.CuadrillaCandidata;
import co.alumbrado.operaciones.dominio.Punto;
import co.alumbrado.operaciones.dominio.ReglasMembresia.Miembro;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tablas cuadrilla, tecnico y miembro_cuadrilla. */
@Repository
public class JdbcCuadrillaRepositorio implements CuadrillaRepositorio {

    private static final String COLUMNAS = """
            c.id, c.nombre, c.zona_base_id, c.activa,
            ST_Y(c.base::geometry) AS lat, ST_X(c.base::geometry) AS lon""";

    private final JdbcClient jdbc;

    public JdbcCuadrillaRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long crear(String nombre, int zonaId, Punto base) {
        return jdbc.sql("""
                        INSERT INTO cuadrilla (nombre, zona_base_id, base)
                        VALUES (:nombre, :zona, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography)
                        RETURNING id
                        """)
                .param("nombre", nombre)
                .param("zona", zonaId)
                .param("lat", base.lat())
                .param("lon", base.lon())
                .query(Long.class)
                .single();
    }

    @Override
    public void actualizar(long id, String nombre, int zonaId, Punto base) {
        jdbc.sql("""
                        UPDATE cuadrilla SET nombre = :nombre, zona_base_id = :zona,
                               base = ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography
                        WHERE id = :id
                        """)
                .param("nombre", nombre)
                .param("zona", zonaId)
                .param("lat", base.lat())
                .param("lon", base.lon())
                .param("id", id)
                .update();
    }

    @Override
    public boolean existeNombre(String nombre, Long exceptoId) {
        if (exceptoId == null) {
            return jdbc.sql("SELECT EXISTS (SELECT 1 FROM cuadrilla WHERE lower(nombre) = lower(:nombre))")
                    .param("nombre", nombre).query(Boolean.class).single();
        }
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM cuadrilla WHERE lower(nombre) = lower(:nombre) AND id <> :id)")
                .param("nombre", nombre).param("id", exceptoId).query(Boolean.class).single();
    }

    @Override
    public Optional<Cuadrilla> buscar(long id) {
        return jdbc.sql("SELECT " + COLUMNAS + " FROM cuadrilla c WHERE c.id = :id")
                .param("id", id)
                .query((rs, n) -> cuadrilla(rs))
                .optional();
    }

    @Override
    public List<Cuadrilla> listar() {
        return jdbc.sql("SELECT " + COLUMNAS + " FROM cuadrilla c ORDER BY c.nombre")
                .query((rs, n) -> cuadrilla(rs))
                .list();
    }

    @Override
    public List<Miembro> miembros(long cuadrillaId, LocalDate fecha) {
        return jdbc.sql("""
                        SELECT t.usuario_idp, t.nombre, m.es_responsable
                        FROM miembro_cuadrilla m JOIN tecnico t ON t.id = m.tecnico_id
                        WHERE m.cuadrilla_id = :cuadrilla AND m.fecha = :fecha
                        ORDER BY m.es_responsable DESC, t.nombre
                        """)
                .param("cuadrilla", cuadrillaId)
                .param("fecha", fecha)
                .query((rs, n) -> new Miembro(rs.getString("usuario_idp"), rs.getString("nombre"),
                        rs.getBoolean("es_responsable")))
                .list();
    }

    @Override
    public Optional<Long> cuadrillaDelTecnico(String usuarioIdp, LocalDate fecha) {
        return jdbc.sql("""
                        SELECT m.cuadrilla_id
                        FROM miembro_cuadrilla m JOIN tecnico t ON t.id = m.tecnico_id
                        WHERE t.usuario_idp = :usuario AND m.fecha = :fecha
                        """)
                .param("usuario", usuarioIdp)
                .param("fecha", fecha)
                .query(Long.class)
                .optional();
    }

    @Override
    public void reemplazarMiembros(long cuadrillaId, LocalDate fecha, List<Miembro> miembros) {
        jdbc.sql("DELETE FROM miembro_cuadrilla WHERE cuadrilla_id = :cuadrilla AND fecha = :fecha")
                .param("cuadrilla", cuadrillaId)
                .param("fecha", fecha)
                .update();
        for (Miembro m : miembros) {
            long tecnicoId = jdbc.sql("""
                            INSERT INTO tecnico (usuario_idp, nombre) VALUES (:usuario, :nombre)
                            ON CONFLICT (usuario_idp) DO UPDATE SET nombre = EXCLUDED.nombre
                            RETURNING id
                            """)
                    .param("usuario", m.usuarioIdp().trim())
                    .param("nombre", m.nombre().trim())
                    .query(Long.class)
                    .single();
            jdbc.sql("""
                            INSERT INTO miembro_cuadrilla (cuadrilla_id, tecnico_id, fecha, es_responsable)
                            VALUES (:cuadrilla, :tecnico, :fecha, :responsable)
                            """)
                    .param("cuadrilla", cuadrillaId)
                    .param("tecnico", tecnicoId)
                    .param("fecha", fecha)
                    .param("responsable", m.esResponsable())
                    .update();
        }
    }

    @Override
    public List<CuadrillaCandidata> conMiembrosEn(LocalDate fecha) {
        return jdbc.sql("""
                        SELECT c.id, c.nombre, ST_Y(c.base::geometry) AS lat, ST_X(c.base::geometry) AS lon
                        FROM cuadrilla c
                        WHERE c.activa
                          AND EXISTS (SELECT 1 FROM miembro_cuadrilla m WHERE m.cuadrilla_id = c.id AND m.fecha = :fecha)
                        ORDER BY c.nombre
                        """)
                .param("fecha", fecha)
                .query((rs, n) -> new CuadrillaCandidata(rs.getLong("id"), rs.getString("nombre"),
                        new Punto(rs.getDouble("lat"), rs.getDouble("lon"))))
                .list();
    }

    private static Cuadrilla cuadrilla(ResultSet rs) throws SQLException {
        return new Cuadrilla(rs.getLong("id"), rs.getString("nombre"), rs.getInt("zona_base_id"),
                new Punto(rs.getDouble("lat"), rs.getDouble("lon")), rs.getBoolean("activa"));
    }
}
