#!/usr/bin/env bash
#
# build-minimal-jre.sh — build a ~47 MB jlink runtime for the sentiment API.
#
# The stock jlink module set from the task description produces a ~61 MB
# runtime because java.desktop (needed by Spring Boot's java.beans usage)
# pulls in AWT, Swing, printing, sound and their native libraries. This script:
#   1. builds a java.desktop jmod that contains only java.beans (+ stubs for
#      the packages required by the module descriptor);
#   2. strips build-time ModuleHashes from the 16 linked modules so jlink
#      accepts the trimmed java.desktop;
#   3. links the minimal runtime.
#
# Usage: build-minimal-jre.sh [output-dir]   (default: /opt/jre)
#
set -euo pipefail

OUT="${1:-/opt/jre}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
WORK="${WORK_DIR:-/tmp/minimal-jre}"

MODULES=(
    java.base java.datatransfer java.xml java.prefs java.desktop
    java.instrument java.logging java.management java.security.sasl
    java.naming java.net.http java.security.jgss jdk.crypto.ec
    jdk.management jdk.unsupported jdk.zipfs
)
ADD_MODULES="$(IFS=,; echo "${MODULES[*]}")"

if [ ! -d "${JAVA_HOME}/jmods" ]; then
    echo "JAVA_HOME does not contain jmods: ${JAVA_HOME}" >&2
    exit 1
fi

rm -rf "${WORK}" "${OUT}"
mkdir -p "${WORK}/jmods"
cp "${JAVA_HOME}"/jmods/*.jmod "${WORK}/jmods/"

echo "==> minimal java.desktop"
mkdir -p "${WORK}/desktop"
jmod extract --dir "${WORK}/desktop" "${JAVA_HOME}/jmods/java.desktop.jmod"
python3 "${SCRIPT_DIR}/make-minimal-desktop.py" "${WORK}/desktop/classes" "${WORK}/desktop-min"
rm -f "${WORK}/jmods/java.desktop.jmod"
jmod create --class-path "${WORK}/desktop-min" --compress zip-6 "${WORK}/jmods/java.desktop.jmod"

echo "==> strip build-time module hashes"
for module in "${MODULES[@]}"; do
    rm -rf "${WORK}/extract"
    mkdir -p "${WORK}/extract"
    jmod extract --dir "${WORK}/extract" "${WORK}/jmods/${module}.jmod"
    python3 "${SCRIPT_DIR}/strip-module-hashes.py" "${WORK}/extract/classes/module-info.class" >/dev/null
    rm -f "${WORK}/jmods/${module}.jmod"

    args=(--class-path "${WORK}/extract/classes" --compress zip-6)
    [ -d "${WORK}/extract/lib" ] && args+=(--libs "${WORK}/extract/lib")
    [ -d "${WORK}/extract/conf" ] && args+=(--config "${WORK}/extract/conf")
    [ -d "${WORK}/extract/bin" ] && args+=(--cmds "${WORK}/extract/bin")
    [ -d "${WORK}/extract/man" ] && args+=(--man-pages "${WORK}/extract/man")
    [ -d "${WORK}/extract/legal" ] && args+=(--legal-notices "${WORK}/extract/legal")
    jmod create "${args[@]}" "${WORK}/jmods/${module}.jmod"
done

echo "==> jlink ${ADD_MODULES}"
jlink \
    --module-path "${WORK}/jmods" \
    --add-modules "${ADD_MODULES}" \
    --output "${OUT}" \
    --strip-debug --no-header-files --no-man-pages --compress=zip-6
rm -rf "${OUT}/legal"

echo "==> runtime size"
du -sh "${OUT}"
