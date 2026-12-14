#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
cd "$(dirname "$0")/../.."
config=${INSUREAI_CONFIG_DIR:-/etc/insureai}
state=${INSUREAI_STATE_DIR:-/var/lib/insureai-deploy}
install -d -m 700 "$state" "$state/backups"
install -d -m 755 "$state/public"
exec 9>"$state/lock"
flock 9
prefix=$(cat "$config/registry-prefix")
SITE_DOMAIN=$(cat "$config/site-domain")
export SITE_DOMAIN
[[ $prefix =~ ^ghcr\.io/[a-z0-9][a-z0-9._-]*/[a-z0-9][a-z0-9._-]*$ ]]
[[ $SITE_DOMAIN =~ ^[a-z0-9][a-z0-9.-]*\.[a-z]{2,}$ ]]
tmp=$(mktemp -d "$state/tmp.XXXXXX")
container=
cleanup() {
    if [[ -n $container ]]; then docker rm "$container" >/dev/null || true; fi
    rm -rf -- "$tmp"
}
trap cleanup EXIT
load_manifest() {
    local -a lines
    mapfile -t lines < "$1"
    [[ ${#lines[@]} == 3 ]] || return 1
    [[ ${lines[0]} =~ ^[0-9a-f]{40}$ && ${lines[1]} =~ ^sha256:[0-9a-f]{64}$ && ${lines[2]} =~ ^sha256:[0-9a-f]{64}$ ]] || return 1
    commit=${lines[0]}
    export API_IMAGE="$prefix-api@${lines[1]}" PORTAL_IMAGE="$prefix-portal@${lines[2]}"
}
compose() {
    docker compose --env-file "$config/production.env" -p insureai-oci \
        -f compose.yaml -f deploy/oracle-cloud/compose.oci.yaml "$@"
}
backup() {
    local dump="$state/backups/$(date -u +%Y%m%dT%H%M%SZ)-$$.dump"
    compose exec -T db pg_dump -U insureai_owner -d insureai -Fc > "$tmp/db.dump"
    compose exec -T db pg_restore --list < "$tmp/db.dump" >/dev/null
    mv "$tmp/db.dump" "$dump"
    echo "Database backup created: $dump"
}
activate() {
    compose up -d --no-deps --force-recreate --wait --wait-timeout 240 backend frontend edge
    # Probe the frontend proxy and aggregate API health without publishing Actuator.
    compose exec -T frontend wget -qO- http://127.0.0.1:8080/actuator/health |
        python3 -c 'import json,sys; sys.exit(json.load(sys.stdin).get("status") != "UP")'
    curl --fail --silent --show-error --retry 12 --retry-all-errors --retry-delay 5 --max-time 10 \
        --resolve "$SITE_DOMAIN:443:127.0.0.1" "https://$SITE_DOMAIN/" -o /dev/null
}
record() {
    install -m 600 "$1" "$tmp/current"
    printf '%s\n' "$commit" > "$tmp/commit"
    chmod 644 "$tmp/commit"
    mv "$tmp/commit" "$state/public/commit"
    mv "$tmp/current" "$state/current"
}
case "${1:-}" in
backup)
    load_manifest "$state/current"; backup; exit ;;
resume)
    rm -f "$state/hold" ;;
rollback)
    [[ -s $state/previous ]] || { echo 'No previous successful release.' >&2; exit 1; }
    touch "$state/hold"
    load_manifest "$state/previous"
    activate
    record "$state/previous"
    echo 'Previous images active. Automatic promotion is paused.'
    exit ;;
poll)
    [[ ! -e $state/hold ]] || { echo 'Promotion paused; inspect the journal before resuming.'; exit 0; } ;;
*) echo "Usage: $0 poll|backup|rollback|resume" >&2; exit 2 ;;
esac
channel="$prefix-release:production"
docker pull "$channel" >/dev/null
image=$(docker image inspect "$channel" --format '{{.Id}}')
container=$(docker create "$image" /unused)
docker cp "$container:/release" "$tmp/candidate"
load_manifest "$tmp/candidate"
if cmp -s "$tmp/candidate" "$state/current"; then exit 0; fi
compose config --quiet
compose pull backend frontend
compose run --rm --no-deps init
compose up -d --no-deps --wait --wait-timeout 900 db redis rabbit scanner
compose run --rm --no-deps queues
backup
# Preserve the last healthy pair before mutating the application. A failed
# promotion holds this channel for operator review, including on the first run.
touch "$state/hold"
if [[ -s $state/current ]]; then
    install -m 600 "$state/current" "$tmp/previous"
    mv "$tmp/previous" "$state/previous"
fi
compose run --rm --no-deps migrate
activate
record "$tmp/candidate"
rm -f "$state/hold"
echo "Healthy release: $commit"
