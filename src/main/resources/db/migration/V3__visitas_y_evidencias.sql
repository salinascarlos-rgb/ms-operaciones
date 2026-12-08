-- V3: consultas de visitas y evidencias (Actions 14 a 17).

-- Visitas de una orden (historial de la orden y respuesta de la auditoría).
CREATE INDEX visita_orden_idx ON visita (orden_id);

-- Fotos de una visita.
CREATE INDEX evidencia_visita_idx ON evidencia (visita_id);

-- Cola del auditor: visitas reparadas que ms-reportes ya pasó a REPARADO y siguen sin dictamen.
CREATE INDEX visita_cola_auditoria_idx ON visita (sincronizada_en)
    WHERE lista_para_auditoria AND NOT sin_efecto;
