#!/usr/bin/env bash
set -euo pipefail
scripts=$(realpath "$(dirname "$0")")
out=$(realpath "$1")
cd "$out"
sha256sum -c debian-trixie-arm64.tar.gz.sha256
scratch=$(mktemp -d)
stage="$scratch/tree"
mkdir "$stage"
volume="$scratch/volume"
mkdir "$volume"
trap 'if mountpoint -q "$volume"; then umount "$volume" || exit 1; fi; rm -rf -- "$scratch"' EXIT
tar -xzf debian-trixie-arm64.tar.gz -C "$stage" \
  --numeric-owner --same-permissions --acls --xattrs --xattrs-include='*' \
  --xattrs-exclude='security.selinux' \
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
mke2fs -q -t ext4 -b 4096 -F "$stage.img"
mount -o loop,nodev,nosuid "$stage.img" "$volume"
rmdir "$volume/lost+found"
flags=(--numeric-owner --acls --xattrs --xattrs-include='*' --xattrs-exclude=security.selinux)
tar "${flags[@]}" -C "$stage" -cf - . | tar "${flags[@]}" --same-permissions -C "$volume" -xf -
umount "$volume"
mount -o loop,ro,noload,nodev,nosuid "$stage.img" "$volume"
python3 "$scripts/rootfs-metadata.py" "$stage" "$volume"
umount "$volume"
e2fsck -fn "$stage.img"
gzip -n -3 -c "$stage.img" > "$image.gz"
sha256sum "$image.gz" > "$image.gz.sha256"
debugfs -R 'ls -l /' "$stage.img" > /dev/null 2>&1 || { echo "==> ERROR: ext4 image unreadable" >&2; exit 1; }
printf 'uml1-arm64-trixie %s %s %s %s %s\n' "${ROOTFS_VERSION:?}" \
  "$(stat -c %s "$image.gz")" "$(sha256sum "$image.gz" | cut -d' ' -f1)" \
  "$(stat -c %s "$stage.img")" "$(sha256sum "$stage.img" | cut -d' ' -f1)" > uml.manifest
