#!/usr/bin/env bash
# Publica en eventos.reportes un evento de prueba, como lo haría ms-reportes, para trabajar ms-operaciones solo.
#   dev/eventos/publicar.sh registrado REPORTE [PRIORIDAD] [LAT] [LON]   principal nuevo con la luminaria identificada
#   dev/eventos/publicar.sh anulado    REPORTE                           el reporte se anuló (saga 4)
#   dev/eventos/publicar.sh rechazo    REPORTE ORDEN                     ms-reportes no pudo programarlo (saga 1, C1)
#   dev/eventos/publicar.sh reparado   REPORTE ORDEN VISITA              el reporte pasó a REPARADO (la visita va al auditor)
#   dev/eventos/publicar.sh noaplicada REPORTE ORDEN VISITA              el reporte estaba anulado (saga 2, compensación)
set -euo pipefail

uuid() { cat /proc/sys/kernel/random/uuid; }
ahora() { date +%Y-%m-%dT%H:%M:%S%:z; }
radicado() { echo "AP-$(date +%Y)-$(tr -dc 'A-HJ-NP-Z0-9' < /dev/urandom | head -c 6)"; }

tipo="${1:?Uso: publicar.sh registrado|anulado|rechazo|reparado|noaplicada REPORTE [...]}"
reporte="${2:?Falta el id del reporte}"

case "$tipo" in
  registrado)
    evento="ReporteRegistrado"
    prioridad="${3:-NORMAL}"; lat="${4:-3.4372}"; lon="${5:--76.5225}"
    payload=$(cat <<JSON
{"reporte_id": $reporte, "radicado": "$(radicado)", "tipo": "PRINCIPAL", "principal_id": null,
 "luminaria_id": $reporte, "poste_codigo": "P-$reporte", "poste_ubicacion": {"lat": $lat, "lon": $lon},
 "ubicacion": {"lat": $lat, "lon": $lon}, "zona_id": 1, "tipo_falla": "APAGADA", "prioridad": "$prioridad",
 "vence_en": null, "canal": "MOVIL", "reincidencia_de": null}
JSON
) ;;
  anulado)
    evento="ReporteAnulado"
    payload="{\"reporte_id\": $reporte, \"motivo\": \"REPORTE_FALSO\", \"vinculados_ids\": []}" ;;
  rechazo)
    evento="ProgramacionRechazada"
    orden="${3:?Falta el id de la orden}"
    payload="{\"reporte_id\": $reporte, \"orden_id\": $orden, \"motivo\": \"YA_PROGRAMADO\"}" ;;
  reparado)
    evento="ReporteReparado"
    orden="${3:?Falta el id de la orden}"; visita="${4:?Falta el id de la visita}"
    payload="{\"reporte_id\": $reporte, \"orden_id\": $orden, \"visita_id\": $visita}" ;;
  noaplicada)
    evento="ReparacionNoAplicada"
    orden="${3:?Falta el id de la orden}"; visita="${4:?Falta el id de la visita}"
    payload="{\"reporte_id\": $reporte, \"orden_id\": $orden, \"visita_id\": $visita, \"motivo\": \"REPORTE_ANULADO\"}" ;;
  *) echo "Tipo desconocido: $tipo" >&2; exit 1 ;;
esac

sobre=$(cat <<JSON
{"event_id": "$(uuid)", "tipo": "$evento", "version_esquema": 1, "entidad_id": $reporte, "version_entidad": 0,
 "ocurrido_en": "$(ahora)", "registrado_en": "$(ahora)", "actor_id": "prueba", "actor_rol": "SISTEMA",
 "correlation_id": "$(uuid)", "causation_id": null, "payload": $payload}
JSON
)
docker compose exec -T redis-eventos redis-cli XADD eventos.reportes '*' tipo "$evento" sobre "$sobre" > /dev/null
echo "Publicado $evento del reporte $reporte en eventos.reportes"
