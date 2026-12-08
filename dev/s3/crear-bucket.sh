#!/bin/sh
# Crea el bucket de fotos y su regla de ciclo de vida (igual que deploy/s3/crear-buckets.sh del proyecto).
set -e
S3="aws --endpoint-url http://s3:8333 s3api"
$S3 head-bucket --bucket alumbrado-evidencias 2>/dev/null || $S3 create-bucket --bucket alumbrado-evidencias

# Lo que nunca se confirmó (sagas 2 y 7, y las fotos de visitas sin confirmar) se borra a los 7 días; la evidencia se guarda 2 años.
cat > /tmp/evidencias.json <<'JSON'
{
  "Rules": [
    { "ID": "pendientes", "Filter": { "Prefix": "pendientes/" }, "Status": "Enabled", "Expiration": { "Days": 7 } },
    { "ID": "evidencias", "Filter": { "Prefix": "evidencias/" }, "Status": "Enabled", "Expiration": { "Days": 730 } }
  ]
}
JSON
$S3 put-bucket-lifecycle-configuration --bucket alumbrado-evidencias \
  --lifecycle-configuration file:///tmp/evidencias.json
echo "Bucket listo"
