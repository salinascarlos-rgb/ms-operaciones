-- V4: historial de reasignaciones de órdenes entre cuadrillas (Action 8, saga 5).
-- Permite aceptar la visita de la cuadrilla anterior si ocurrió antes del traslado.

CREATE TABLE reasignacion (
    id                     BIGSERIAL PRIMARY KEY,
    orden_id               BIGINT NOT NULL REFERENCES orden(id),
    cuadrilla_anterior_id  INT NOT NULL REFERENCES cuadrilla(id),
    cuadrilla_nueva_id     INT NOT NULL REFERENCES cuadrilla(id),
    ruta_nueva_id          BIGINT NOT NULL REFERENCES ruta(id),
    version_orden_anterior INT NOT NULL,          -- la versión que conocía la cuadrilla anterior
    actor_id               VARCHAR(60) NOT NULL,
    reasignada_en          TIMESTAMPTZ NOT NULL,
    CHECK (cuadrilla_anterior_id <> cuadrilla_nueva_id)
);
CREATE INDEX reasignacion_orden_idx ON reasignacion (orden_id, reasignada_en DESC);
