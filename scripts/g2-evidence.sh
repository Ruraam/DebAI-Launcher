#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
pkg=dev.debailauncher.direct
serial="${ANDROID_SERIAL:-$(adb devices | awk 'NR > 1 && $2 == "device" { print $1; exit }')}"
[ -n "$serial" ] || { echo "g2-evidence: no device in adb devices" >&2; exit 1; }
out="${1:-g2-evidence-$(date +%Y%m%d-%H%M%S)}"
mkdir -p "$out"

adb -s "$serial" exec-out screencap -p >"$out/screen.png"
adb -s "$serial" logcat -d -s direct >"$out/direct.log"
adb -s "$serial" shell run-as "$pkg" cat files/direct/boot.log >"$out/boot.log" 2>/dev/null || true
adb -s "$serial" shell run-as "$pkg" ls -l files/direct/uml/hostfs >"$out/hostfs.txt" 2>/dev/null || true
adb -s "$serial" shell ps -A | grep -E 'foot|debai|libuml|umlrun|umnet|umpasst|vhost' >"$out/processes.txt" || true
{
  echo "commit $(git -C "$ROOT" rev-parse HEAD)"
  echo "date $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  adb -s "$serial" shell getprop ro.product.model
  adb -s "$serial" shell getprop ro.build.version.release
  adb -s "$serial" shell dumpsys package "$pkg" | grep -E 'versionName|firstInstallTime|lastUpdateTime' || true
} >"$out/provenance.txt"

echo "$out"
