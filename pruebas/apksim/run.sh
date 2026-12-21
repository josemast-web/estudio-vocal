#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
image=ghcr.io/aglose/apksim:0.101.0@sha256:cab7e95b8b68bb8617203e546cadd7c71fab453a7cb21d937a704342bba5bfec
apk="$PWD/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$apk" ]] || { echo 'Compila primero con bash gradlew :app:assembleDebug' >&2; exit 1; }
out=$(mktemp -d "$PWD/app/build/apksim-XXXXXX")
echo "Resultados en $out"
# Only the APK and the UI test enter the container. No published ports or network.
container=$(docker create --network none --init --entrypoint python3 \
    -v "$apk:/work/app.apk:ro" -v "$PWD/pruebas/apksim/estudio.py:/work/estudio.py:ro" \
    "$image" -u /work/estudio.py)
trap 'docker rm -f "$container" >/dev/null' EXIT
status=0
docker start -a "$container" || status=$?
docker cp "$container:/work/results/." "$out/"
exit "$status"
