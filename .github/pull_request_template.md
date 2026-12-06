## Qué cambia

<!-- Resumen corto de los cambios y por qué. Si atiende una Job Story o una historia del backlog, enlazarla. -->

## Cómo se probó

<!-- Pruebas nuevas o cambiadas, y los curl que sirven para revisarlo a mano. -->

## Revisión

- [ ] `make test` pasa en local y el job `ci` está en verde
- [ ] Si cambia la API, `docs/api.yml` está actualizado (y se avisa al equipo del BFF para regenerar su contrato)
- [ ] Si cambia la base, hay una migración nueva en `db/migration` (nunca se edita una que ya se fusionó)
- [ ] Si se publica o cambia un evento, está en el catálogo de eventos del repositorio de alumbrado
- [ ] Los términos siguen el glosario (reporte, radicado, orden, cuadrilla, ruta, jornada…)
- [ ] Revisado por otro integrante del equipo
