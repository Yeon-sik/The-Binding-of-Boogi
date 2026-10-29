#!/bin/sh
set -eu
# Set this only after mounting and verifying the Railway Volume at /data.
if [ "${NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY:-}" != "true" ]; then
  echo "Set NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true after mounting a persistent Volume at /data." >&2
  exit 1
fi
exec java -Djava.awt.headless=true -Dfile.encoding=UTF-8 \
  -cp /app/classes GameServer --bind 0.0.0.0 --max-clients "${MAX_CLIENTS:-8}"
