#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WAYPIPE_COMMIT=243ac16067dda3b93455a26f7ecaff59d60bdc83
WAYPIPE_VERSION=0.11.3
NDK_VERSION="$(sed -n 's/^NDK_VERSION=//p' "$ROOT/scripts/fetch-proot.sh")"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' "$ROOT/local.properties" 2>/dev/null)}"
NDK="$SDK/ndk/$NDK_VERSION"
TOOL="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
API=29

export PATH="$HOME/.cargo/bin:$PATH"
command -v cargo >/dev/null || { echo "cargo is required" >&2; exit 1; }
[ -d "$NDK" ] || { echo "no NDK at $NDK" >&2; exit 1; }
rustup target list --installed | grep -qx aarch64-linux-android ||
  { echo "rustup target add aarch64-linux-android" >&2; exit 1; }
rustup target list --installed | grep -qx aarch64-unknown-linux-gnu ||
  { echo "rustup target add aarch64-unknown-linux-gnu" >&2; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
SRC="$WORK/waypipe"
git init -q "$SRC"
git -C "$SRC" fetch -q --depth 1 https://gitlab.freedesktop.org/mstoeckl/waypipe.git "$WAYPIPE_COMMIT"
git -C "$SRC" checkout -q FETCH_HEAD
[ "$(git -C "$SRC" rev-parse HEAD)" = "$WAYPIPE_COMMIT" ] || { echo "waypipe: not $WAYPIPE_COMMIT" >&2; exit 1; }
[ "$(sed -n 's/^version = "\(.*\)"/\1/p' "$SRC/Cargo.toml" | head -1)" = "$WAYPIPE_VERSION" ] ||
  { echo "waypipe: Cargo.toml is not $WAYPIPE_VERSION" >&2; exit 1; }

export CC_aarch64_linux_android="$TOOL/aarch64-linux-android$API-clang"
export AR_aarch64_linux_android="$TOOL/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOL/aarch64-linux-android$API-clang"

echo "building waypipe $WAYPIPE_VERSION for Android/Bionic"
(cd "$SRC" && cargo build --release --no-default-features --target aarch64-linux-android)

echo "building waypipe $WAYPIPE_VERSION for the Debian guest"
(cd "$SRC" && cargo build --release --no-default-features --target aarch64-unknown-linux-gnu)

JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
ASSETS="$ROOT/app/src/main/assets/waypipe"
mkdir -p "$JNI" "$ASSETS"
cp "$SRC/target/aarch64-linux-android/release/waypipe" "$JNI/libwaypipe.so"
cp "$SRC/target/aarch64-unknown-linux-gnu/release/waypipe" "$ASSETS/waypipe"
"$TOOL/llvm-strip" "$JNI/libwaypipe.so"
llvm-strip "$ASSETS/waypipe" 2>/dev/null || strip "$ASSETS/waypipe"
chmod 755 "$JNI/libwaypipe.so" "$ASSETS/waypipe"
printf '%s\n' "$WAYPIPE_COMMIT" > "$ASSETS/.source"
printf '%s\n' "$WAYPIPE_COMMIT" > "$JNI/.waypipe-source"

file "$JNI/libwaypipe.so" "$ASSETS/waypipe"
sha256sum "$JNI/libwaypipe.so" "$ASSETS/waypipe"
