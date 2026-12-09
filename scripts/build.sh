#!/bin/sh
# Sauberer Build mit Tests (POSIX-Shell). Aufruf aus beliebigem Verzeichnis:
#   scripts/build.sh            # kompiliert mit --release 27 (Projektvorgabe)
#   JAVA_RELEASE=21 scripts/build.sh   # nur für vorläufige Prüfung ohne JDK 27
#   SKIP_TESTS=1 scripts/build.sh      # nur kompilieren
set -eu
# Java kodiert Dateinamen nach dem Gebietsschema; ohne Angabe (POSIX) scheitern Pfade mit Umlauten.
if [ -z "${LC_ALL:-}${LC_CTYPE:-}${LANG:-}" ] && locale -a 2>/dev/null | grep -qi '^c\.utf-\{0,1\}8$'; then
  export LC_ALL=C.UTF-8
fi
cd "$(dirname "$0")/.."
RELEASE="${JAVA_RELEASE:-27}"

echo "== Java-Umgebung =="
java -version 2>&1 | grep -v "Picked up" || true
javac -version 2>&1 | grep -v "Picked up" || true

# Nur die eigenen Build-Artefakte bereinigen.
rm -rf build/main build/test
mkdir -p build/main build/test

# Argumentdateien: sortiert, ein korrekt quotierter Pfad pro Zeile (Leerzeichen erlaubt).
find src/main/java -name '*.java' | LC_ALL=C sort | sed 's/\\/\\\\/g; s/"/\\"/g; s/.*/"&"/' > build/main-sources.txt
find src/test/java -name '*.java' | LC_ALL=C sort | sed 's/\\/\\\\/g; s/"/\\"/g; s/.*/"&"/' > build/test-sources.txt

echo "== Kompilieren (--release $RELEASE) =="
javac --release "$RELEASE" -encoding UTF-8 -Xlint:all -Xlint:-serial -d build/main @build/main-sources.txt
javac --release "$RELEASE" -encoding UTF-8 -cp build/main -d build/test @build/test-sources.txt

# Ressourcen kopieren.
if [ -d src/main/resources ]; then cp -R src/main/resources/. build/main/; fi
if [ -d src/test/resources ]; then cp -R src/test/resources/. build/test/; fi

if [ "${SKIP_TESTS:-0}" != "1" ]; then
  echo "== Tests =="
  java -ea -Djava.awt.headless=true -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "build/main:build/test" de.verkehrssimulation.tests.AllTests
fi
echo "== Build erfolgreich =="
