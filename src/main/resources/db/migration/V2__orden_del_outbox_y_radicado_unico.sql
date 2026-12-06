-- V2: orden estable del outbox y búsqueda por radicado en la proyección.

-- Los eventos de una transacción comparten creado_en y el id es un UUID al azar: la secuencia garantiza que el
-- publicador los envíe en el orden en que se guardaron (por ejemplo, OrdenCancelada después de RutaAsignada).
ALTER TABLE outbox ADD COLUMN secuencia BIGSERIAL;
DROP INDEX outbox_pendientes_idx;
CREATE INDEX outbox_pendientes_idx ON outbox (secuencia) WHERE publicado_en IS NULL;

-- El supervisor arma las rutas con radicados: cada radicado es de un solo reporte.
CREATE UNIQUE INDEX reporte_asignable_radicado_idx ON reporte_asignable (radicado);
CREATE INDEX reporte_asignable_zona_idx ON reporte_asignable (zona_id) WHERE asignable;
