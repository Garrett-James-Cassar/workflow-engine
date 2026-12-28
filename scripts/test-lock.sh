#!/usr/bin/env bash
# One full test run at a time on this machine, across every project (they run the machine out of memory together).
# Usage: scripts/test-lock.sh <command...>. Waits its turn, then runs the command. Nested calls pass straight through.
[ -n "${FLEET_TEST_LOCK_HELD:-}" ] && exec "$@"
LOCK="${FLEET_TEST_LOCK:-/tmp/fleet-test.lock}"
waited=0 unowned=0
until mkdir "$LOCK" 2>/dev/null; do
  owner=$(cat "$LOCK/pid" 2>/dev/null)
  if [ -z "$owner" ]; then unowned=$((unowned + 1)); else unowned=0; fi
  if { [ -n "$owner" ] && ! kill -0 "$owner" 2>/dev/null; } || [ "$unowned" -ge 3 ]; then
    mv "$LOCK" "$LOCK.stale.$$" 2>/dev/null && rm -rf "$LOCK.stale.$$"   # the holder died
    continue
  fi
  [ $((waited % 60)) -eq 0 ] && echo "test-lock: waiting for $(cat "$LOCK/what" 2>/dev/null || echo 'another test run') (pid ${owner:-?})" >&2
  sleep 5
  waited=$((waited + 5))
done
echo $$ > "$LOCK/pid"
echo "$(basename "$PWD"): $*" > "$LOCK/what"
trap 'rm -rf "$LOCK"' EXIT
trap 'exit 130' INT TERM HUP
FLEET_TEST_LOCK_HELD=1 "$@"
