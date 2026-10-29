#!/bin/sh
set -eu
exec java -Djava.awt.headless=true -Dfile.encoding=UTF-8 \
  -cp /app/classes GameServer --bind 0.0.0.0 --port "${PORT:-5000}" --max-clients "${MAX_CLIENTS:-8}"
