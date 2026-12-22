#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
PIDS=()

cleanup() {
  for p in "${PIDS[@]}"; do kill "$p" 2>/dev/null || true; done
  rm -rf "$TMP"
}
trap cleanup EXIT

if ! command -v foot >/dev/null; then
  echo "test-debai-wl-agent: foot is not installed, skipped"
  exit 0
fi

CC="${CC:-gcc}"
"$CC" -O2 -Wall -Wextra -I "$ROOT/guest/debai-wl" -o "$TMP/agent" "$ROOT/guest/debai-wl/agent.c"
"$CC" -O2 -Wall -Wextra -shared -fPIC -I "$ROOT/guest/debai-wl" -o "$TMP/fake.so" \
  "$ROOT/guest/debai-wl/fake-debai-wl.c" -ldl

mkfifo "$TMP/in"
LD_PRELOAD="$TMP/fake.so" "$TMP/agent" "$TMP/wl-0" - "$ROOT/guest/debai-wl/g2-keymap.xkb" \
  <"$TMP/in" 2>"$TMP/agent.log" &
PIDS+=($!)
exec 3>"$TMP/in"

(
  tail -n +1 -F "$TMP/agent.log" 2>/dev/null | while IFS= read -r line; do
    case "$line" in
      *"transport: frame slot="*)
        id=${line#*transport: frame slot=}
        id=${id%% *}
        printf 'release %s\n' "$id" >"$TMP/in"
        ;;
    esac
  done
) &
PIDS+=($!)

WAYLAND_DISPLAY="$TMP/wl-0" foot 2>"$TMP/foot.log" &
PIDS+=($!)
sleep 3

for k in 35 23 38 24 25; do
  echo "key $k 1" >&3
  sleep 0.3
  echo "key $k 0" >&3
  sleep 0.3
done

sleep 1
exec 3>&-
for p in "${PIDS[@]}"; do kill "$p" 2>/dev/null || true; done
wait 2>/dev/null || true

if ! grep -q " 700x457 " "$TMP/agent.log"; then
  echo "test-debai-wl-agent: no frame sent with the 700x457 geometry the flags should carry" >&2
  tail -20 "$TMP/agent.log" >&2
  exit 1
fi

if ! grep -q "copy=0,0 700x457" "$TMP/agent.log"; then
  echo "test-debai-wl-agent: the first frame was not copied whole" >&2
  exit 1
fi

if ! grep -Eq "copy=[0-9]+,[0-9]+ [0-9]+x[0-9]+" "$TMP/agent.log" ||
  [ "$(grep -c 'copy=0,0 700x457' "$TMP/agent.log")" -ge "$(grep -c 'transport: frame' "$TMP/agent.log")" ]; then
  echo "test-debai-wl-agent: no frame reused a slot with a partial damage copy" >&2
  exit 1
fi

if ! awk '
  /^frame surface=/ { h = $0; sub(/.*hash=/, "", h); want = h }
  /^transport: frame/ {
    h = $0; sub(/.*hash=/, "", h); split(h, f, " "); got = f[1]
    n++
    if (want == "" || got != want) bad++
  }
  END {
    if (bad) { print "hash mismatches: " bad; exit 1 }
    if (n < 5) { print "only " n " transport frames"; exit 1 }
    print "transport frames checked: " n
  }' "$TMP/agent.log"; then
  echo "test-debai-wl-agent: slot hashes do not match the frames they carry" >&2
  exit 1
fi

if ! grep -q "released by the compositor" "$TMP/agent.log"; then
  echo "test-debai-wl-agent: no slot was acknowledged by the simulated compositor" >&2
  exit 1
fi

if grep "transport: frame" "$TMP/agent.log" | grep -qv "MATCH"; then
  echo "test-debai-wl-agent: the backend hash did not match the frame for every send" >&2
  exit 1
fi

echo "test-debai-wl-agent: ok"
