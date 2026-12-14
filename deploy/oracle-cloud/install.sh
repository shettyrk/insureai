#!/usr/bin/env bash
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo 'Run with sudo.' >&2; exit 1; }
[[ $(uname -m) == x86_64 ]] || { echo 'This release channel targets AMD64.' >&2; exit 1; }
root=$(cd "$(dirname "$0")/../.." && pwd)
dest=/opt/insureai
[[ "$root" != "$dest" ]] || { echo 'Install from a separate checked-out release directory.' >&2; exit 1; }
docker compose version >/dev/null
install -d -m 755 "$dest/deploy/oracle-cloud"
install -m 644 "$root/compose.yaml" "$dest/"
for name in init-secrets.sh queues.sh database.sh; do install -m 755 "$root/deploy/$name" "$dest/deploy/"; done
for name in compose.oci.yaml Caddyfile trusted-edge.conf; do install -m 644 "$root/deploy/oracle-cloud/$name" "$dest/deploy/oracle-cloud/"; done
install -m 755 "$root/deploy/oracle-cloud/release.sh" "$dest/deploy/oracle-cloud/"
install -d -m 700 /etc/insureai
if [[ ! -e /etc/insureai/production.env ]]; then install -m 600 "$root/deploy/oracle-cloud/production.env.example" /etc/insureai/production.env; fi
install -m 644 "$root"/deploy/oracle-cloud/insureai-release.{timer,service} /etc/systemd/system/
systemctl daemon-reload
echo 'Host files installed. Configure /etc/insureai and the registry login before enabling the timer.'
