#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
version=${1:-0.1.10}
out=${2:-debai-uml-supervisor_${version}_all.deb}
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
mkdir -p "$stage/usr/lib/debai" "$stage/usr/share/doc/debai-uml-supervisor" "$stage/DEBIAN"
install -m 755 guest/uml/supervisor.pl "$stage/usr/lib/debai/uml-supervisor.pl"
install -Dm755 guest/uml/xdg-open "$stage/usr/lib/debai/bin/xdg-open"
install -m755 guest/uml/callback.pl "$stage/usr/lib/debai/uml-callback"
ln -s xdg-open "$stage/usr/lib/debai/bin/x-www-browser"
install -m 755 guest/uml/shutdown.pl "$stage/usr/lib/debai/uml-shutdown.pl"
install -m 755 guest/uml/supervisor-systemd "$stage/usr/lib/debai/uml-supervisor-systemd"
install -Dm644 guest/uml/debai-uml-supervisor.service "$stage/usr/lib/systemd/system/debai-uml-supervisor.service"
install -m 644 guest/uml/copyright "$stage/usr/share/doc/debai-uml-supervisor/copyright"
cat > "$stage/DEBIAN/control" <<CONTROL
Package: debai-uml-supervisor
Version: $version
Section: utils
Priority: optional
Architecture: all
Maintainer: Ruraam <112347754+Ruraam@users.noreply.github.com>
Depends: perl (>= 5.40), bash, coreutils, util-linux, mount
Description: UML guest supervisor for DebAI-Launcher
 Permanent in-guest supervisor speaking the framed Android/Linux
 protocol: parallel command sessions, PTY sessions via ptmx,
 signals and clean shutdown. Installed from the shared Debian
 recipe for new images or from the probe media disk on existing
 ones; updates after that ride APT/Debup like any Debian package.
CONTROL
chmod 755 "$stage" "$stage/DEBIAN"
dpkg-deb --build --root-owner-group "$stage" "$out"
echo "$out"
