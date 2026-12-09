#!/bin/sh
# Startet die Anwendung aus dem zuletzt gebauten Stand (vorher scripts/build.sh).
set -eu
# Java kodiert Dateinamen nach dem Gebietsschema; ohne Angabe (POSIX) scheitern Pfade mit Umlauten.
if [ -z "${LC_ALL:-}${LC_CTYPE:-}${LANG:-}" ] && locale -a 2>/dev/null | grep -qi '^c\.utf-\{0,1\}8$'; then
  export LC_ALL=C.UTF-8
fi
cd "$(dirname "$0")/.."
exec java -cp build/main de.verkehrssimulation.app.Main "$@"
