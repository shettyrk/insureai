#!/bin/sh
set -eu
umask 077
generate() {
 if [ ! -s "/secrets/$1" ]; then
   if [ -n "$2" ]; then printf '%s' "$2" > "/secrets/$1.tmp"
   else head -c 32 /dev/urandom | base64 > "/secrets/$1.tmp"; fi
   mv "/secrets/$1.tmp" "/secrets/$1"
 fi
}
generate DATABASE_PASSWORD "${DATABASE_PASSWORD:-}"
generate MIGRATION_PASSWORD "${MIGRATION_PASSWORD:-}"
generate JWT_KEY "${JWT_KEY:-}"
generate DATA_KEY "${DATA_KEY:-}"
generate BROKER_PASSWORD "${BROKER_PASSWORD:-}"
generate BOOTSTRAP_PASSWORD "${BOOTSTRAP_PASSWORD:-}"
# Local containers mount their own volume, with no host network file service.
chmod 755 /secrets
chown 999:999 /secrets/DATABASE_PASSWORD /secrets/MIGRATION_PASSWORD
mkdir -p /runtime
for variable in DATABASE_PASSWORD JWT_KEY DATA_KEY BROKER_PASSWORD BOOTSTRAP_PASSWORD; do
 cp "/secrets/$variable" "/runtime/$variable"; chown 10001:10001 "/runtime/$variable"
done
