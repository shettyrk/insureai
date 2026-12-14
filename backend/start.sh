#!/bin/sh
set -eu
if [ -d /run/insureai ]; then
  for variable in DATABASE_PASSWORD JWT_KEY DATA_KEY BOOTSTRAP_PASSWORD BROKER_PASSWORD; do
    export "$variable=$(cat "/run/insureai/$variable")"
  done
fi
exec java -cp "/app/insureai.jar:/app/lib/*" io.insureai.InsureAI "$@"
