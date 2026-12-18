#!/usr/bin/env bash
set -euo pipefail
scripts=$(realpath "$(dirname "$0")")
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cd "$work"
mkdir -p tree/{usr/bin,var/cache/man,tmp}
touch tree/usr/bin/{bash,perl} tree/var/cache/man/witness
chown 12345:23456 tree/var/cache/man{,/witness}
test "$(stat -c %u:%g tree/var/cache/man/witness)" = 12345:23456
chmod 6755 tree/usr/bin/bash
test "$(stat -c %a tree/usr/bin/bash)" = 6755
chmod 755 tree/usr/bin/perl
chmod 1777 tree/tmp
ln tree/usr/bin/bash tree/usr/bin/hard
ln -s bash tree/usr/bin/link
setfacl -m u:12346:rw tree/var/cache/man/witness
setfacl -dm g:23457:rx tree/var/cache/man
setfattr -n user.test -v hello tree/usr/bin/bash
setcap cap_net_raw+ep tree/usr/bin/perl
getcap tree/usr/bin/perl | grep -F cap_net_raw=ep
archive=debian-trixie-arm64.tar.gz
"$scripts/pack-rootfs.sh" tree "$archive"
sha256sum "$archive" > "$archive.sha256"
ROOTFS_VERSION=1 "$scripts/build-uml-image.sh" .
