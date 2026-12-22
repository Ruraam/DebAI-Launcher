#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets/debai-wl"
mkdir -p "$OUT"
if [ -z "${CC:-}" ]; then
  if [ "$(uname -m)" = aarch64 ]; then CC=gcc; else CC=aarch64-linux-gnu-gcc; fi
fi
"$CC" -O2 -Wall -Wextra -static -I "$ROOT/guest/debai-wl" -o "$OUT/debai-wl-agent" "$ROOT/guest/debai-wl/agent.c"
cp "$ROOT/guest/debai-wl/g2-keymap.xkb" "$OUT/g2-keymap.xkb"
file "$OUT/debai-wl-agent"
sha256sum "$OUT/debai-wl-agent" "$OUT/g2-keymap.xkb"
