#!/bin/sh
set -eu
# Set this only after mounting and verifying the Railway Volume at /data.
if [ "${NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY:-}" != "true" ]; then
  echo "Set NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true after mounting a persistent Volume at /data." >&2
  exit 1
fi
if ! awk '$5 == "/data" { mounted = 1 } END { exit !mounted }' /proc/self/mountinfo; then
  echo "A persistent volume must be mounted at /data before starting the game server." >&2
  exit 1
fi
echo "VOLUME_MOUNT=/data"
exec java -Djava.awt.headless=true -Dfile.encoding=UTF-8 \
  -cp '/app/classes:/app/lib/*' networkgame.server.GameServer --bind 0.0.0.0 --max-clients "${MAX_CLIENTS:-8}"
