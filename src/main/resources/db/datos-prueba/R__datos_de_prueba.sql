-- Cuadrillas de prueba para desarrollo. Solo se carga con el perfil dev. Es repetible: ignora lo que ya existe.
-- La zona 1 es la Comuna 19 del catálogo de prueba de ms-reportes (C19), la zona 2 la Comuna 2 (C02).
-- La membresía del día se asigna con PUT /cuadrillas/{id}/miembros (ver api.http), porque depende de la fecha.

INSERT INTO cuadrilla (nombre, zona_base_id, base) VALUES
  ('Cuadrilla 4', 1, ST_SetSRID(ST_MakePoint(-76.5250, 3.4400), 4326)::geography),
  ('Cuadrilla 7', 2, ST_SetSRID(ST_MakePoint(-76.5300, 3.4550), 4326)::geography)
ON CONFLICT (nombre) DO NOTHING;

INSERT INTO tecnico (usuario_idp, nombre) VALUES
  ('tec-118', 'Luis Pérez'),
  ('tec-121', 'Ana Ríos'),
  ('tec-130', 'Jhon Mosquera')
ON CONFLICT (usuario_idp) DO NOTHING;
