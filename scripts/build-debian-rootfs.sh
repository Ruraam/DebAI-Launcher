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

# The explicit package list. Everything here was verified present in
# trixie/main arm64 (docs/phase0/ROOTFS-DESIGN.md section 6). Renames
# from the Arch list: ttf-dejavu->fonts-dejavu-core,
# ttf-jetbrains-mono->fonts-jetbrains-mono, fd->fd-find (fdfind),
# inetutils->hostname, pulseaudio-alsa->libasound2-plugins.
# Absent from trixie and therefore NOT included: dua-cli,
# ttf-nerd-fonts-symbols-mono (see ROOTFS-DESIGN section 6).
PACKAGES=(
  # core: TLS, the package tools Debup needs, session services
  ca-certificates curl jq dbus-daemon xkb-data libxkbcommon-tools
  sudo hostname openssh-server
  # terminal and its fonts
  foot fonts-dejavu-core fonts-jetbrains-mono
  # command line tools (the Debian counterparts of the Arch base list)
  btop fastfetch neovim starship eza bat fd-find ripgrep fzf zoxide
  tmux gum tealdeer man-db less inxi whois git bash-completion
  micro libasound2-plugins
  # audio: AudioBridge runs pulseaudio with module-pipe-sink
  pulseaudio
)

command -v mmdebstrap >/dev/null || { echo "mmdebstrap is required (apt-get install mmdebstrap)" >&2; exit 1; }

WORK_DIR="${WORK_DIR:-}"
CREATED_WORK=""
if [ -z "$WORK_DIR" ]; then
  WORK_DIR="$(mktemp -d)"
  # mmdebstrap's unshare mode writes as the mapped namespace user; a
  # 0700 mktemp directory is not writable from inside that namespace.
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

# Post-processing writes files into the built tree directly. No hook
# semantics to depend on, and nothing here starts a service.
echo "==> applying DebAI guest configuration"
# APT under PRoot: the _apt sandbox user cannot drop privileges there.
# This is the one deliberate apt deviation; repository signatures are
# still fully verified (no AllowUnauthenticated, no trusted=yes).
mkdir -p "$ROOTFS_DIR/etc/apt/apt.conf.d"
printf '%s\n' 'APT::Sandbox::User "root";' > "$ROOTFS_DIR/etc/apt/apt.conf.d/99-debai-pr"
# No service starts during installs: there is no init in the guest.
printf '#!/bin/sh\nexit 101\n' > "$ROOTFS_DIR/usr/sbin/policy-rc.d"
chmod 755 "$ROOTFS_DIR/usr/sbin/policy-rc.d"
# Sources in deb822 form, HTTPS only, signed by the archive keyring
# that ships in the base system. mmdebstrap's own sources.list is
# replaced so the guest never depends on the build-time mirror.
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
# resolv.conf is written by the launcher from Android's DNS (LinuxDns);
# never ship the build host's.
rm -f "$ROOTFS_DIR/etc/resolv.conf"
touch "$ROOTFS_DIR/etc/resolv.conf"
# The launcher writes a machine-id (dbus refuses an empty one); the
# image ships it empty on purpose, filled at first install.
rm -f "$ROOTFS_DIR/etc/machine-id"
touch "$ROOTFS_DIR/etc/machine-id"
# No build-time state: apt lists and cached .debs are re-fetched by the
# bootstrap step, logs would date installations from the build.
rm -rf "$ROOTFS_DIR/var/lib/apt/lists"/*
rm -rf "$ROOTFS_DIR/var/cache/apt/archives"/*.deb
rm -rf "$ROOTFS_DIR/var/cache/fontconfig"/* "$ROOTFS_DIR/var/log/apt"/*
rm -f "$ROOTFS_DIR/var/log/dpkg.log" "$ROOTFS_DIR/var/log/dpkg.log."* \
  "$ROOTFS_DIR/var/log/alternatives.log"
rm -f "$ROOTFS_DIR/var/lib/dpkg/lock" "$ROOTFS_DIR/var/lib/dpkg/lock-frontend"
find "$ROOTFS_DIR/var/log" -type f -exec truncate -s 0 {} +

# Manifest: one "package version architecture" line per installed
# package, sorted. dpkg-query reads the built rootfs database.
MANIFEST="$OUT_DIR/debian-trixie-arm64.manifest.txt"
dpkg-query --root="$ROOTFS_DIR" -W -f='${Package} ${Version} ${Architecture}\n' \
  | LC_ALL=C sort > "$MANIFEST"
PACKAGE_COUNT="$(wc -l < "$MANIFEST" | tr -d ' ')"

# Deterministic tar metadata where we control it: sorted names, fixed
# mtimes from SOURCE_DATE_EPOCH (git commit time when available),
# numeric 0:0 owners. Contents may still differ run to run (see the
# header of this script reads) — the SHA-256 is generated and pinned
# per release, not assumed stable across builds.
EPOCH="${SOURCE_DATE_EPOCH:-$(git -C "$ROOT" log -1 --format=%ct 2>/dev/null || echo 0)}"
echo "==> packing $TARBALL (SOURCE_DATE_EPOCH=$EPOCH)"
tar --sort=name --mtime="@$EPOCH" --owner=0 --group=0 --numeric-owner \
  -C "$ROOTFS_DIR" -czf "$OUT_DIR/$TARBALL" .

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

echo "==> done"
cat "$OUT_DIR/debian-trixie-arm64.sizes.txt"
cat "$OUT_DIR/$TARBALL.sha256"
