#!/usr/bin/env bash
set -euo pipefail
out=$(realpath "$1")
cd "$out"
sha256sum -c debian-trixie-arm64.tar.gz.sha256
scratch=$(mktemp -d)
stage="$scratch/tree"
mkdir "$stage"
trap 'rm -rf -- "$scratch"' EXIT
tar -xzf debian-trixie-arm64.tar.gz -C "$stage" \
  --exclude='./dev/*' \
  --exclude='./etc/apt/apt.conf.d/99-debai-pr' \
  --exclude='./etc/apt/apt.conf.d/99mmdebstrap' \
  --exclude='./usr/sbin/policy-rc.d' \
  --exclude='./etc/ssh/ssh_host_*'
test -x "$stage/usr/bin/bash"
test -x "$stage/usr/bin/perl"
test ! -e "$stage/etc/apt/apt.conf.d/99-debai-pr"
image=debian-trixie-arm64.ext4
truncate -s 1024M "$stage.img"
mke2fs -q -t ext4 -b 4096 -d "$stage" -F "$stage.img"
e2fsck -fn "$stage.img"
gzip -n -3 -c "$stage.img" > "$image.gz"
sha256sum "$image.gz" > "$image.gz.sha256"
printf 'uml1-arm64-trixie %s %s %s %s %s\n' "${ROOTFS_VERSION:?}" \
  "$(stat -c %s "$image.gz")" "$(sha256sum "$image.gz" | cut -d' ' -f1)" \
  "$(stat -c %s "$stage.img")" "$(sha256sum "$stage.img" | cut -d' ' -f1)" > uml.manifest
