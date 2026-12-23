#!/usr/bin/env sh
set -eu

export JAVA_TOOL_OPTIONS=""
export _JAVA_OPTIONS=""

BASE_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"

if [ ! -f "$BASE_DIR/app.jar" ]; then
    echo "[ERROR] app.jar tidak ditemukan di $BASE_DIR." >&2
    exit 1
fi

if [ -x "$BASE_DIR/jre/bin/java" ]; then
    JAVA_BIN="$BASE_DIR/jre/bin/java"
elif command -v java >/dev/null 2>&1; then
    JAVA_BIN="$(command -v java)"
else
    echo "[ERROR] Java 21 LTS tidak ditemukan. Pastikan folder jre/ ada di samping run.sh." >&2
    exit 1
fi

exec "$JAVA_BIN" -Xms128m -Xmx2g -XX:+UseZGC -XX:+ZGenerational -Dfile.encoding=UTF-8 -jar "$BASE_DIR/app.jar"