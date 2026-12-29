#!/bin/sh
# Lab 01 - hypercorn: one WebSocket message that goes past the size limit.
#   1/2 hypercorn 0.18.0: the limit is not enforced
#   2/2 hypercorn 0.19.0: the limit is enforced
# Needs Docker, with 3 GB of memory for the container. The build downloads the packages once;
# the lab itself runs with --network none.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; cd "$HERE" || exit 2
IMAGE=websocket-limits-lab01

run() {  # $1 = hypercorn release
  docker build -q --build-arg HYPERCORN="$1" -t "$IMAGE:$1" . >/dev/null || { echo "[!] docker build failed"; exit 2; }
  docker run --rm --init --network none --memory 3g --memory-swap 3g --cap-drop ALL \
    ${FORCE_COLOR:+-e FORCE_COLOR=1} ${NO_COLOR:+-e NO_COLOR=1} "$IMAGE:$1" sh -c '
      python3 -m hypercorn app:app --bind 127.0.0.1:8000 >/tmp/server.log 2>&1 &
      PID=$!
      for i in $(seq 1 60); do grep -q "Running on" /tmp/server.log && break; sleep 0.5; done
      grep -q "Running on" /tmp/server.log || { echo "[!] server did not start"; tail -5 /tmp/server.log; exit 2; }
      python3 attack.py "$PID" 8000'
}

echo "== 1/2 hypercorn 0.18.0"
run 0.18.0; OLD=$?
echo
echo "== 2/2 hypercorn 0.19.0"
run 0.19.0; NEW=$?
echo
if [ "$OLD" -eq 0 ] && [ "$NEW" -eq 1 ]; then
  echo "LAB 01 OK: memory growth reproduced on 0.18.0, stopped on 0.19.0"
  exit 0
fi
echo "LAB 01 UNEXPECTED (0.18.0=$OLD 0.19.0=$NEW)"; exit 2
