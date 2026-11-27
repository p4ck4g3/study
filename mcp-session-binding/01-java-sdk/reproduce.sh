#!/bin/sh
# Lab 01 - MCP Java SDK: a session id used by another authenticated user.
#   1/2 vulnerable: SESSION_BINDING=off (authentication only)
#   2/2 fixed     : SESSION_BINDING=on  (each session bound to the user who created it)
# Needs Docker. The build downloads the Maven dependencies once; the lab itself runs with --network none.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; cd "$HERE"
IMAGE=mcp-session-binding-lab01
docker build -q -t "$IMAGE" . >/dev/null || { echo "[!] docker build failed"; exit 2; }

run() {  # $1 = SESSION_BINDING
  docker run --rm --network none -e SESSION_BINDING="$1" ${FORCE_COLOR:+-e FORCE_COLOR=1} ${NO_COLOR:+-e NO_COLOR=1} \
    "$IMAGE" sh -c '
      : >/tmp/server.log; java -cp "/lab/target/classes:$(cat /lab/cp.txt)" lab.NotesServer 8080 >/tmp/server.log 2>&1 &
      for i in $(seq 1 60); do grep -q READY /tmp/server.log && break; sleep 1; done
      grep READY /tmp/server.log || { echo "[!] server did not start"; tail -5 /tmp/server.log; exit 2; }
      python3 -I /lab/attack.py 8080'
}

echo "== 1/2 vulnerable: authentication only (SESSION_BINDING=off)"
run off; VULN=$?
echo
echo "== 2/2 fixed: session bound to its user (SESSION_BINDING=on)"
run on; FIXED=$?
echo
if [ "$VULN" -eq 0 ] && [ "$FIXED" -eq 1 ]; then
  echo "LAB 01 OK: cross-user session use reproduced without binding, refused with binding"
  exit 0
fi
echo "LAB 01 UNEXPECTED (vulnerable=$VULN fixed=$FIXED)"; exit 2
