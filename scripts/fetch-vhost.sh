#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK_VERSION="$(sed -n 's/^NDK_VERSION=//p' "$ROOT/scripts/fetch-proot.sh")"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' "$ROOT/local.properties" 2>/dev/null)}"
NDK="$SDK/ndk/$NDK_VERSION"
TOOL="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
API=29

export PATH="$HOME/.cargo/bin:$PATH"
command -v cargo >/dev/null || { echo "cargo is required" >&2; exit 1; }
[ -d "$NDK" ] || { echo "no NDK at $NDK" >&2; exit 1; }
rustup target list --installed | grep -qx aarch64-linux-android || { echo "rustup target add aarch64-linux-android" >&2; exit 1; }

export CC_aarch64_linux_android="$TOOL/aarch64-linux-android$API-clang"
export AR_aarch64_linux_android="$TOOL/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOL/aarch64-linux-android$API-clang"

(cd "$ROOT/host/vhost" && cargo build --release --target aarch64-linux-android)
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$JNI"
cp "$ROOT/host/vhost/target/aarch64-linux-android/release/debai-vhost" "$JNI/libdebaivhost.so"
"$TOOL/llvm-strip" "$JNI/libdebaivhost.so"
chmod 755 "$JNI/libdebaivhost.so"
file "$JNI/libdebaivhost.so"
sha256sum "$JNI/libdebaivhost.so"
