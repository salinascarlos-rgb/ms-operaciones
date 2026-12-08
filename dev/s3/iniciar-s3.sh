#!/bin/sh
# Arranca SeaweedFS con la API de S3 y un usuario con las claves del archivo .env.
set -e
# Las claves se escriben dentro de un JSON: solo se aceptan caracteres que no haya que escapar.
case "$S3_ACCESS_KEY$S3_SECRET_KEY" in
  *[!A-Za-z0-9._-]*|"") echo "S3_ACCESS_KEY y S3_SECRET_KEY solo pueden tener letras, numeros, punto, guion y guion bajo" >&2; exit 1 ;;
esac
cat > /tmp/s3.json <<EOF
{
  "identities": [
    {
      "name": "alumbrado",
      "credentials": [{ "accessKey": "$S3_ACCESS_KEY", "secretKey": "$S3_SECRET_KEY" }],
      "actions": ["Admin", "Read", "Write", "List", "Tagging"]
    }
  ]
}
EOF
exec weed server -dir=/data -s3 -s3.port=8333 -s3.config=/tmp/s3.json
