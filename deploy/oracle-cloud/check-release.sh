#!/usr/bin/env bash
# Exercise the host release state machine with local Docker and HTTPS test doubles.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export INSUREAI_CONFIG_DIR="$tmp/config" INSUREAI_STATE_DIR="$tmp/state" TEST_DIR="$tmp"
mkdir -p "$tmp"/{bin,config}
echo ghcr.io/example/insureai > "$tmp/config/registry-prefix"
echo insurance.example.com > "$tmp/config/site-domain"
cat > "$tmp/bin/docker" <<'MOCK'
#!/usr/bin/env bash
set -eu
echo "$*" >> "$TEST_DIR/commands"
case "$1" in
    image|create) echo fixture ;;
    cp) cp "$TEST_DIR/candidate" "$3" ;;
    compose)
        case "$*" in
            *'pg_dump '*) echo dump ;;
            *'pg_restore '*) cat >/dev/null ;;
            *'wget '*) echo '{"status":"UP"}' ;;
            *'run --rm --no-deps migrate') test ! -e "$TEST_DIR/fail-migration" ;;
        esac ;;
esac
MOCK
printf '#!/bin/sh\nexit 0\n' > "$tmp/bin/curl"
chmod +x "$tmp/bin/"*
export PATH="$tmp/bin:$PATH"
candidate() {
    printf '%040d\nsha256:%064d\nsha256:%064d\n' "$1" "$1" "$1" > "$tmp/candidate"
}
candidate 1
"$here/release.sh" poll
cmp "$tmp/candidate" "$tmp/state/current"
"$here/release.sh" poll
test "$(grep -c 'run --rm --no-deps migrate' "$tmp/commands")" = 1
candidate 2
touch "$tmp/fail-migration"
if "$here/release.sh" poll; then exit 1; fi
test -e "$tmp/state/hold"
cmp "$tmp/state/previous" "$tmp/state/current"
rm "$tmp/fail-migration"
"$here/release.sh" resume
cmp "$tmp/candidate" "$tmp/state/current"
"$here/release.sh" rollback
candidate 1
cmp "$tmp/candidate" "$tmp/state/current"
test -e "$tmp/state/hold"
echo malformed > "$tmp/candidate"
if "$here/release.sh" resume; then exit 1; fi
echo 'Passed first deploy, no-op poll, failed migration, resume, rollback and invalid manifest checks.'
