#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets/debai-wl"
mkdir -p "$OUT"
if [ -z "${CC:-}" ]; then
  if [ "$(uname -m)" = aarch64 ]; then CC=gcc; else CC=aarch64-linux-gnu-gcc; fi
fi
"$CC" -O2 -Wall -Wextra -o "$OUT/debai-wl-test" "$ROOT/guest/debai-wl/debai-wl-test.c" -I "$ROOT/guest/debai-wl"
file "$OUT/debai-wl-test"
sha256sum "$OUT/debai-wl-test"
