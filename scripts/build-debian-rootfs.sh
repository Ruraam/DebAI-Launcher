#!/usr/bin/env bash
# Builds the Debian 13 (trixie) arm64 rootfs tarball for DebAI-Launcher.
#
# Reproducible in the documented sense: pinned suite and package list,
# official signed Debian repositories, normalized tar metadata. It does
# NOT claim bit-for-bit reproducibility until demonstrated (generated
# files inside dpkg's database can differ between runs).
#
# Outputs (in dist/ by default):
#   debian-trixie-arm64.tar.gz            the rootfs archive
#   debian-trixie-arm64.tar.gz.sha256     its SHA-256 (bare filename)
#   debian-trixie-arm64.manifest.txt      "package version architecture" per line
#   debian-trixie-arm64.sizes.txt         compressed/uncompressed sizes, package count
#
# Environment:
#   ROOTFS_VERSION   version label recorded in sizes/manifest headers (default: git short sha or "dev")
#   OUT_DIR          output directory (default: dist)
#   WORK_DIR         scratch directory (default: mktemp -d, removed on exit)
#   MIRROR           Debian mirror (default: https://deb.debian.org/debian)
#   SUITE            Debian suite (default: trixie)
#   KEEP_WORK=1      keep the unpacked rootfs directory for inspection
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT/dist}"
MIRROR="${MIRROR:-https://deb.debian.org/debian}"
SUITE="${SUITE:-trixie}"
ARCH="arm64"
TARBALL="debian-trixie-arm64.tar.gz"
if [ -z "${ROOTFS_VERSION:-}" ]; then
  ROOTFS_VERSION="$(git -C "$ROOT" rev-parse --short=12 HEAD 2>/dev/null || echo dev)"
fi
mkdir -p "$OUT_DIR"

PACKAGES=(
  ca-certificates curl jq e2fsprogs iproute2 dbus-daemon xkb-data libxkbcommon-tools
  sudo hostname openssh-server
  foot fonts-dejavu-core fonts-jetbrains-mono
  btop fastfetch neovim starship eza bat fd-find ripgrep fzf zoxide
  tmux gum tealdeer man-db less inxi whois git bash-completion
  micro libasound2-plugins
  pulseaudio
)

command -v mmdebstrap >/dev/null || { echo "mmdebstrap is required (apt-get install mmdebstrap)" >&2; exit 1; }

WORK_DIR="${WORK_DIR:-}"
CREATED_WORK=""
if [ -z "$WORK_DIR" ]; then
  WORK_DIR="$(mktemp -d)"
  chmod 755 "$WORK_DIR"
  CREATED_WORK=1
fi
cleanup() {
  if [ -n "$CREATED_WORK" ] && [ "${KEEP_WORK:-}" != "1" ]; then
    rm -rf -- "$WORK_DIR"
  fi
}
trap cleanup EXIT
ROOTFS_DIR="$WORK_DIR/rootfs"

INCLUDE_CSV="$(IFS=,; echo "${PACKAGES[*]}")"

echo "==> mmdebstrap: $SUITE $ARCH (version $ROOTFS_VERSION) -> $ROOTFS_DIR"
START_SECONDS=$SECONDS
mmdebstrap \
  --mode="${MMDEBSTRAP_MODE:-unshare}" \
  --format=directory \
  --architectures="$ARCH" \
  --variant=minbase \
  --include="$INCLUDE_CSV" \
  --aptopt='APT::Sandbox::User "root"' \
  "$SUITE" "$ROOTFS_DIR" "$MIRROR"
BUILD_SECONDS=$((SECONDS - START_SECONDS))
echo "==> mmdebstrap finished in ${BUILD_SECONDS}s"

SUPERVISOR_DEB="$WORK_DIR/debai-uml-supervisor_0.1.10_all.deb"
"$ROOT/scripts/build-uml-supervisor-deb.sh" 0.1.10 "$SUPERVISOR_DEB" >/dev/null
INIT_DEB="$WORK_DIR/debai-uml-init.deb"
"$ROOT/scripts/build-uml-init-deb.sh" "$INIT_DEB" >/dev/null
dpkg --root="$ROOTFS_DIR" --install "$SUPERVISOR_DEB" "$INIT_DEB" >/dev/null

echo "==> applying DebAI guest configuration"
# proot: the _apt sandbox user cannot drop privileges there; APT::Sandbox::User "root"
# keeps repository signatures fully verified (no AllowUnauthenticated, no trusted=yes).
mkdir -p "$ROOTFS_DIR/etc/apt/apt.conf.d"
printf '%s\n' 'APT::Sandbox::User "root";' > "$ROOTFS_DIR/etc/apt/apt.conf.d/99-debai-pr"
printf '#!/bin/sh\nexit 101\n' > "$ROOTFS_DIR/usr/sbin/policy-rc.d"
chmod 755 "$ROOTFS_DIR/usr/sbin/policy-rc.d"
rm -f "$ROOTFS_DIR/etc/apt/sources.list"
mkdir -p "$ROOTFS_DIR/etc/apt/sources.list.d"
cat > "$ROOTFS_DIR/etc/apt/sources.list.d/debian.sources" <<'SOURCES'
Types: deb
URIs: https://deb.debian.org/debian
Suites: trixie trixie-updates
Components: main
Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

Types: deb
URIs: https://security.debian.org/debian-security
Suites: trixie-security
Components: main
Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
SOURCES
# Android: the launcher writes resolv.conf from its DNS servers; never ship the build host's.
rm -f "$ROOTFS_DIR/etc/resolv.conf"
touch "$ROOTFS_DIR/etc/resolv.conf"
rm -f "$ROOTFS_DIR/etc/machine-id"
touch "$ROOTFS_DIR/etc/machine-id"
rm -rf "$ROOTFS_DIR/var/lib/apt/lists"/*
rm -rf "$ROOTFS_DIR/var/cache/apt/archives"/*.deb
rm -rf "$ROOTFS_DIR/var/cache/fontconfig"/* "$ROOTFS_DIR/var/log/apt"/*
rm -f "$ROOTFS_DIR/var/log/dpkg.log" "$ROOTFS_DIR/var/log/dpkg.log."* \
  "$ROOTFS_DIR/var/log/alternatives.log"
rm -f "$ROOTFS_DIR/var/lib/dpkg/lock" "$ROOTFS_DIR/var/lib/dpkg/lock-frontend"
find "$ROOTFS_DIR/var/log" -type f -exec truncate -s 0 {} +

MANIFEST="$OUT_DIR/debian-trixie-arm64.manifest.txt"
dpkg-query --root="$ROOTFS_DIR" -W -f='${Package} ${Version} ${Architecture}\n' \
  | LC_ALL=C sort > "$MANIFEST"
PACKAGE_COUNT="$(wc -l < "$MANIFEST" | tr -d ' ')"

chroot "$ROOTFS_DIR" /usr/sbin/e2fsck -V
truncate -s 32M "$WORK_DIR/check.ext4"
mkfs.ext4 -q -F "$WORK_DIR/check.ext4"
cp "$WORK_DIR/check.ext4" "$ROOTFS_DIR/tmp/check.ext4"
unshare --mount --propagation private --mount-proc="$ROOTFS_DIR/proc" chroot "$ROOTFS_DIR" /usr/sbin/resize2fs -P /tmp/check.ext4
rm "$ROOTFS_DIR/tmp/check.ext4"
test "$(stat -c %u:%g "$ROOTFS_DIR/var/cache/man")" = "$(chroot "$ROOTFS_DIR" id -u man):$(chroot "$ROOTFS_DIR" id -g man)"
"$ROOT/scripts/pack-rootfs.sh" "$ROOTFS_DIR" "$OUT_DIR/$TARBALL"
(cd "$OUT_DIR" && sha256sum "$TARBALL" > "$TARBALL.sha256")

UNCOMPRESSED_BYTES="$(tar -tvf "$OUT_DIR/$TARBALL" >/dev/null 2>&1; du -sb "$ROOTFS_DIR" | cut -f1)"
COMPRESSED_BYTES="$(stat -c %s "$OUT_DIR/$TARBALL")"
cat > "$OUT_DIR/debian-trixie-arm64.sizes.txt" <<EOF
version: $ROOTFS_VERSION
suite: $SUITE
architecture: $ARCH
packages: $PACKAGE_COUNT
compressed_bytes: $COMPRESSED_BYTES
uncompressed_bytes: $UNCOMPRESSED_BYTES
build_seconds: $BUILD_SECONDS
EOF

ROOTFS_VERSION="$ROOTFS_VERSION" "$ROOT/scripts/build-uml-image.sh" "$OUT_DIR"

echo "==> done"
cat "$OUT_DIR/debian-trixie-arm64.sizes.txt"
cat "$OUT_DIR/$TARBALL.sha256"
