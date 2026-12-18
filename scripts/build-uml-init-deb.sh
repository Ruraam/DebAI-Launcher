#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
out=${1:-debai-uml-init_0.1.1_all.deb}
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
mkdir -p "$stage/usr/lib/debai" "$stage/usr/share/doc/debai-uml-init" "$stage/DEBIAN"
install -m 755 guest/uml/init.sh "$stage/usr/lib/debai/uml-init"
install -m 755 guest/uml/check-dev.sh "$stage/usr/lib/debai/uml-check-dev"
install -m 644 guest/uml/copyright "$stage/usr/share/doc/debai-uml-init/copyright"
cat > "$stage/DEBIAN/control" <<CONTROL
Package: debai-uml-init
Version: 0.1.1
Section: admin
Priority: optional
Architecture: all
Maintainer: Ruraam <112347754+Ruraam@users.noreply.github.com>
Depends: bash, coreutils, grep, libc-bin, mount, util-linux
Description: Debian device setup and checks for DebAI UML
 Prepare volatile devices and runtime mounts at UML boot.
CONTROL
chmod 755 "$stage" "$stage/DEBIAN"
dpkg-deb --build --root-owner-group "$stage" "$out"
