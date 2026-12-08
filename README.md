# ms-operaciones

Microservicio del **Sistema Integral de Gestión y Reporte de Alumbrado Público**. Maneja el trabajo de campo: **cuadrillas**, **rutas**, **órdenes de trabajo**, **jornadas**, visitas, evidencia y auditoría.

- **Stack:** Java 21, Spring Boot 3, PostgreSQL 16 + PostGIS (`db-operaciones`), Redis Streams (`redis-eventos`).
- **Contrato:** [`docs/api.yml`](docs/api.yml) (OpenAPI 3.0).
- **Escucha** el stream `eventos.reportes` (grupo `ms-operaciones`) y **publica** en `eventos.operaciones` (ADR-0009).
- **Documentación del sistema** (glosario, modelo de dominio, sagas, catálogo de eventos): repositorio `alumbrado-publico-microservicios`, que también es el proyecto paraguas.

## Requisitos

Solo **Docker** (con Docker Compose v2) y **make**.

## Comandos

| Comando | Qué hace |
|---|---|
| `make start` | Levanta el servicio con su base, Redis y S3 (puerto **8082**). Las migraciones corren al arrancar. |
| `make stop` / `make logs` | Detiene / sigue los logs. |
| `make recargar` | Recompila dentro del contenedor; devtools reinicia la app (recarga en caliente). |
| `make test` | Todas las pruebas con cobertura (`target/site/jacoco/index.html`). |
| `make build` | Imagen de producción `ms-operaciones:local`. |
| `make evento E="…"` | Publica un evento de prueba de ms-reportes (ver abajo). |
| `make migrate` / `make clean` / `make psql` / `make redis-cli` | Migraciones, limpieza total y consolas. |

Puertos en el computador: servicio `8082`, PostgreSQL `5434`, Redis `6381`, S3 (SeaweedFS) `8334`. Son distintos a los de ms-reportes para poder tener los dos abiertos a la vez.

## Qué está implementado (primera entrega)

| Operación | Origen | Estado |
|---|---|---|
| Consumir `eventos.reportes` → proyección `reporte_asignable` | Catálogo de eventos | ✔ ReporteRegistrado, LuminariaIdentificada, ReporteVinculado, ReporteDesvinculado, ReportePriorizado |
| `GET /cuadrillas`, `POST /cuadrillas`, `PUT /cuadrillas/{id}`, `PUT /cuadrillas/{id}/miembros` | Action 19 · JS 6.1 | ✔ |
| `GET /rutas/sugerencia` | Query 6 · JS 4.2 | ✔ un grupo por zona |
| `POST /rutas` | Action 7 · saga 1 (T1) | ✔ publica RutaAsignada |
| Compensación C1: `ProgramacionRechazada` → cancelar orden | Saga 1 | ✔ |
| `ReporteAnulado` → cancelar la orden activa | Saga 4 (T2) | ✔ |
| `POST /ordenes/{id}/retirar` | Action 9 · saga 6 | ✔ |
| `GET /jornada`, `POST /jornada/iniciar`, `POST /jornada/finalizar` | Query 7, Actions 11 y 12 · JS 3.1 | ✔ traslado de pendientes al día siguiente |
| `GET /ping`, `GET /health` | ADR-0016 | ✔ |
| `POST /ordenes/{id}/evidencias/urls` | Action 13 · JS 3.2 | ✔ una URL firmada por foto en `pendientes/{id_operacion}/` |
| `POST /ordenes/{id}/visitas` | Action 14 · JS 3.2 | ✔ verifica las fotos en S3, alerta a más de 50 m, publica ReparacionRegistrada o VisitaSinReparacion |
| `ReporteReparado` → la visita entra a la cola del auditor; `ReparacionNoAplicada` → visita sin efecto y orden cancelada | Saga 2 | ✔ |
| `GET /auditoria/pendientes` | Query 8 · JS 5.1 | ✔ primero las que tienen alertas, con URLs de lectura de 5 minutos |
| `POST /auditoria/{visitaId}/aprobar` | Action 15 · JS 5.1 | ✔ publica CierreAprobado |
| `POST /auditoria/{visitaId}/rechazar` | Action 16 · saga 3 | ✔ la orden vuelve de primera a la siguiente jornada; publica CierreRechazado |
| `POST /ordenes/{id}/reasignar` | Action 8 · saga 5 | ✔ publica OrdenReasignada; acepta la visita de la cuadrilla anterior si ocurrió antes del traslado |
| `POST /ordenes/{id}/reprogramar` | Action 10 · JS 4.2 | ✔ la orden SUSPENDIDA vuelve a ASIGNADA en la ruta indicada (puede ser de otra cuadrilla); publica OrdenReprogramada |

## Probar a mano (sin ms-reportes)

Como el servicio se alimenta de los eventos de ms-reportes, `make evento` los simula escribiendo en el stream:

```bash
make start
make evento E="registrado 101 ALTA"            # principal 101 con la luminaria identificada, prioridad ALTA
make evento E="registrado 102 NORMAL 3.4380 -76.5230"
```

Luego, con la extensión REST Client de VS Code, abre [`api.http`](api.http): crea las cuadrillas del día, pide la sugerencia, asigna la ruta y recorre la jornada del técnico. Para ver las compensaciones:

```bash
make evento E="rechazo 101 1"                  # ms-reportes no pudo programar el reporte 101 (orden 1): C1
make evento E="anulado 102"                    # el reporte 102 se anuló: su orden se cancela (saga 4)
make evento E="reparado 101 1 1"               # ms-reportes pasó el 101 a REPARADO: la visita 1 va al auditor
make evento E="noaplicada 101 1 1"             # el 101 estaba anulado: visita sin efecto y orden cancelada (saga 2)
make redis-cli                                 # y dentro: XRANGE eventos.operaciones - +
```

Desde el paraguas (todo el sistema detrás de Traefik) las mismas rutas están en `http://localhost:9080/ms-operaciones/...`, y los eventos los publica ms-reportes de verdad.

## Cómo está organizado

```
src/main/java/co/alumbrado/operaciones/
├── dominio/          Reglas en Java puro: EstadoOrden, OrdenadorParadas, ReglasMembresia, EstadoJornada…
├── aplicacion/       Casos de uso (AsignarRuta, Jornadas, AplicarEventoReportes, CancelarOrden…) y sus puertos
├── infraestructura/  JDBC + PostGIS, consumidor de eventos.reportes, outbox → eventos.operaciones
├── api/              Controladores REST, DTOs, identidad por cabeceras, errores {codigo, mensaje, detalle}
└── salud/            /ping y /health
```

## Eventos

**Publica** en `eventos.operaciones` (outbox, en la misma transacción del cambio): `RutaAsignada`, `OrdenCancelada`, `JornadaIniciada`, `JornadaFinalizada`. Cada mensaje tiene los campos `tipo` y `sobre` (el JSON con el sobre común del catálogo). Cuando un cambio lo causa un evento de otro servicio, el sobre lleva `causation_id` con ese event_id y el actor es `ms-operaciones` / `SISTEMA`.

**Consume** `eventos.reportes` con el grupo `ms-operaciones`:
- Retoma desde donde quedó si el servicio estuvo caído.
- Procesa en orden: si un evento falla, lo reintenta antes de seguir; a los 5 fallos lo copia a `eventos.fallidos` y continúa.
- Es idempotente: guarda el `event_id` en `evento_procesado` en la misma transacción.

## Decisiones de este servicio

- **Identificadores enteros** en la API, como en la base (`SERIAL` / `BIGSERIAL`). El contrato anterior decía `uuid`.
- **El técnico se identifica con su usuario de Keycloak** (`usuario_idp` = `X-Usuario-Id`). Al asignar los miembros de una cuadrilla se registra el técnico; su jornada sale de esa membresía del día, nunca de una cuadrilla que mande el cliente.
- **Una ruta es todo o nada:** si un radicado no sirve, no se crea ninguna orden. Si la cuadrilla ya tiene ruta ese día, las paradas se agregan al final.
- **El orden de paradas** es una heurística simple: mayor prioridad primero y, dentro de cada prioridad, el poste más cercano al último visitado, partiendo de la base. El supervisor lo puede cambiar.
- **SQL explícito con `JdbcClient`**, igual que ms-reportes: consultas PostGIS y bloqueos (`FOR UPDATE`) a la vista.

## Pendientes que dependen de otros repositorios

- **ms-reportes / catálogo de eventos:** `ReporteDesvinculado` debería incluir el `radicado`; sin él, el reporte separado no puede entrar a la proyección (hoy se registra una advertencia y se omite).
- **ms-reportes:** `GET /zonas` debería devolver también el `id` de la zona, porque las cuadrillas y la sugerencia de rutas usan `zona_id`.

## Variables de entorno

| Variable | Para qué | Valor en desarrollo |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | Conexión a `db-operaciones` | `jdbc:postgresql://db-operaciones:5432/operaciones` |
| `EVENTOS_REDIS_URL` | Redis de eventos (el mismo de ms-reportes en el paraguas) | `redis://redis-eventos:6379` |
| `SPRING_PROFILES_ACTIVE` | `dev` agrega cuadrillas y técnicos de prueba | `dev` |

## Flujo de trabajo

Todo cambio entra por una rama `feature/...` y un pull request. La rama `main` está protegida: el job `ci` tiene que pasar antes de fusionar (guía 9).
