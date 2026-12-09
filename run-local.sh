#!/bin/sh
set -eu
cd "$(dirname "$0")"
umask 077
mkdir -p .local
if [ ! -s .local/password ]; then openssl rand -hex 18 > .local/password; fi
export FMY_PASSWORD="$(cat .local/password)"
export FMY_DB="$PWD/.local/pilot.sqlite"
export FMY_BIND=127.0.0.1 FMY_SECURE_COOKIE=false
export SERVER_PORT="${SERVER_PORT:-8187}"
if [ ! -f server/target/pilot-1.0.0.jar ]; then ./build-local.sh; fi
echo "Open http://127.0.0.1:$SERVER_PORT/ and sign in as pilot. Your password is in .local/password."
# Keep the running server readable while Maven repackages the next build.
runtime=$(mktemp -d "${TMPDIR:-/tmp}/fmy-runtime.XXXXXXXX")
cleanup() {
    if [ -n "${server_pid:-}" ]; then kill -TERM "$server_pid" 2>/dev/null || true; fi
    rm -f "$runtime/pilot.jar"
    rmdir "$runtime" 2>/dev/null || true
}
trap cleanup EXIT
trap 'exit 0' INT TERM
cp server/target/pilot-1.0.0.jar "$runtime/pilot.jar"
java -jar "$runtime/pilot.jar" &
server_pid=$!
wait "$server_pid"
