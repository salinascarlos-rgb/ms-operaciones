-- V1: esquema inicial de db-operaciones. Viene de deploy/db/operaciones/01-esquema.sql del repositorio
-- alumbrado-publico-microservicios; desde ahora este servicio es su único dueño (guía 7).
-- Base de datos de ms-operaciones (db-operaciones). PostgreSQL 16 + PostGIS.
-- Cuadrillas, rutas, órdenes, visitas, evidencias y auditorías.
-- reporte_id es solo un identificador: no hay llave foránea hacia db-reportes (otra base, otro contenedor).

CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE cuadrilla (
    id            SERIAL PRIMARY KEY,
    nombre        VARCHAR(60) NOT NULL UNIQUE,
    zona_base_id  INT NOT NULL,
    base          GEOGRAPHY(Point, 4326) NOT NULL,   -- de donde sale el vehículo
    activa        BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE tecnico (
    id           SERIAL PRIMARY KEY,
    usuario_idp  VARCHAR(60) NOT NULL UNIQUE,        -- id del usuario en Keycloak
    nombre       VARCHAR(100) NOT NULL
);

-- Un técnico pertenece a una sola cuadrilla por día.
CREATE TABLE miembro_cuadrilla (
    cuadrilla_id    INT NOT NULL REFERENCES cuadrilla(id),
    tecnico_id      INT NOT NULL REFERENCES tecnico(id),
    fecha           DATE NOT NULL,
    es_responsable  BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (tecnico_id, fecha)
);

CREATE TABLE jornada (
    id             BIGSERIAL PRIMARY KEY,
    cuadrilla_id   INT NOT NULL REFERENCES cuadrilla(id),
    fecha          DATE NOT NULL,
    iniciada_en    TIMESTAMPTZ,
    finalizada_en  TIMESTAMPTZ,
    UNIQUE (cuadrilla_id, fecha)
);

-- Copia local de los reportes principales asignables, alimentada por los eventos de ms-reportes.
CREATE TABLE reporte_asignable (
    reporte_id         BIGINT PRIMARY KEY,
    radicado           VARCHAR(20) NOT NULL,
    ubicacion          GEOGRAPHY(Point, 4326) NOT NULL,   -- punto que marcó quien reportó
    poste_codigo       VARCHAR(30),                       -- nulo hasta que se identifique la luminaria
    poste_ubicacion    GEOGRAPHY(Point, 4326),            -- se usa para la alerta de 50 m de las fotos
    zona_id            INT,
    prioridad          VARCHAR(10) NOT NULL,
    vence_en           TIMESTAMPTZ,
    cantidad_reportes  INT NOT NULL DEFAULT 1,     -- principal + vinculados
    alerta             VARCHAR(100),
    asignable          BOOLEAN NOT NULL DEFAULT TRUE,
    version            INT NOT NULL
);
CREATE INDEX reporte_asignable_ubicacion_idx ON reporte_asignable USING GIST (ubicacion);

CREATE TABLE orden (
    id                   BIGSERIAL PRIMARY KEY,
    reporte_id           BIGINT NOT NULL,
    cuadrilla_id         INT NOT NULL REFERENCES cuadrilla(id),
    estado               VARCHAR(12) NOT NULL CHECK (estado IN
                           ('ASIGNADA', 'SUSPENDIDA', 'EN_REVISION', 'APROBADA', 'CANCELADA')),
    motivo_suspension    VARCHAR(30),
    motivo_cancelacion   VARCHAR(30),
    observacion_auditor  VARCHAR(500),
    version              INT NOT NULL DEFAULT 0,
    creada_en            TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Un reporte no puede tener dos órdenes activas (dos supervisores asignando a la vez).
CREATE UNIQUE INDEX orden_una_activa_por_reporte
    ON orden (reporte_id)
    WHERE estado IN ('ASIGNADA', 'SUSPENDIDA', 'EN_REVISION');

CREATE TABLE ruta (
    id            BIGSERIAL PRIMARY KEY,
    cuadrilla_id  INT NOT NULL REFERENCES cuadrilla(id),
    fecha         DATE NOT NULL,
    UNIQUE (cuadrilla_id, fecha)
);

CREATE TABLE parada (
    ruta_id        BIGINT NOT NULL REFERENCES ruta(id),
    orden_id       BIGINT NOT NULL REFERENCES orden(id),
    posicion       INT NOT NULL,
    vigente        BOOLEAN NOT NULL DEFAULT TRUE,
    motivo_retiro  VARCHAR(30),                  -- REASIGNADA, CANCELADA, YA_ATENDIDA
    PRIMARY KEY (ruta_id, orden_id)
);

CREATE TABLE visita (
    id                     BIGSERIAL PRIMARY KEY,
    orden_id               BIGINT NOT NULL REFERENCES orden(id),
    tecnico_id             INT NOT NULL REFERENCES tecnico(id),
    id_operacion           UUID NOT NULL UNIQUE,     -- Idempotency-Key enviado por la app
    resultado              VARCHAR(12) NOT NULL CHECK (resultado IN ('REPARADA', 'NO_REPARADA')),
    motivo_no_reparacion   VARCHAR(30) CHECK (motivo_no_reparacion IN
                             ('FALTA_MATERIAL', 'ACCESO_IMPEDIDO', 'CONDICIONES_INSEGURAS',
                              'REQUIERE_OTRA_CUADRILLA', 'FALLA_NO_CONSTATADA')),
    observacion_tecnica    VARCHAR(500),
    alertas                VARCHAR(200),
    lista_para_auditoria   BOOLEAN NOT NULL DEFAULT FALSE,   -- se activa al recibir ReporteReparado
    sin_efecto             BOOLEAN NOT NULL DEFAULT FALSE,   -- compensación: reparación no aplicada
    ocurrida_en            TIMESTAMPTZ NOT NULL,     -- hora real en terreno, aunque se sincronice después
    sincronizada_en        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((resultado = 'NO_REPARADA') = (motivo_no_reparacion IS NOT NULL))
);

CREATE TABLE evidencia (
    id            BIGSERIAL PRIMARY KEY,
    visita_id     BIGINT NOT NULL REFERENCES visita(id),
    clave_objeto  VARCHAR(200) NOT NULL,            -- clave en S3; nunca la URL firmada
    tipo          VARCHAR(12) NOT NULL CHECK (tipo IN ('INTERVENIDA', 'ENCENDIDA', 'ANTES')),
    sha256        CHAR(64) NOT NULL,
    latitud       NUMERIC(9, 6),
    longitud      NUMERIC(9, 6),
    tomada_en     TIMESTAMPTZ
);

-- Un solo dictamen por visita; la corrección es una visita nueva.
CREATE TABLE auditoria (
    id           BIGSERIAL PRIMARY KEY,
    visita_id    BIGINT NOT NULL UNIQUE REFERENCES visita(id),
    auditor_id   VARCHAR(60) NOT NULL,
    resultado    VARCHAR(10) NOT NULL CHECK (resultado IN ('APROBADA', 'RECHAZADA')),
    observacion  VARCHAR(500),
    decidida_en  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (resultado = 'APROBADA' OR observacion IS NOT NULL)
);

CREATE TABLE historial_orden (
    id               BIGSERIAL PRIMARY KEY,
    orden_id         BIGINT NOT NULL REFERENCES orden(id),
    estado_anterior  VARCHAR(12),
    estado_nuevo     VARCHAR(12) NOT NULL,
    motivo           VARCHAR(200),
    actor_id         VARCHAR(60) NOT NULL,
    actor_rol        VARCHAR(20) NOT NULL,
    evento_origen_id UUID,                          -- evento que causó el cambio, si vino de otro servicio
    ocurrido_en      TIMESTAMPTZ NOT NULL,
    registrado_en    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Mensajería confiable (ADR-0009) ------------------------------------------

CREATE TABLE outbox (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tipo           VARCHAR(60) NOT NULL,
    entidad_id     BIGINT NOT NULL,
    sobre          JSONB NOT NULL,
    creado_en      TIMESTAMPTZ NOT NULL DEFAULT now(),
    publicado_en   TIMESTAMPTZ
);
CREATE INDEX outbox_pendientes_idx ON outbox (creado_en) WHERE publicado_en IS NULL;

CREATE TABLE evento_procesado (
    event_id      UUID PRIMARY KEY,
    procesado_en  TIMESTAMPTZ NOT NULL DEFAULT now()
);
