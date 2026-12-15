#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
version=${1:-1.21.0-1}
out=${2:-debai-guest_${version}_all.deb}
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
mkdir -p "$stage/usr/local/bin" "$stage/root/.local/share/omalauncher-timemachine" "$stage/root/.local/share/omalauncher" "$stage/usr/share/doc/debai-guest" "$stage/DEBIAN"
for pair in omalauncher omalauncher-link omalauncher-sync owl-check owl-send debup-updates; do
    install -m 755 "app/src/main/assets/$pair.sh" "$stage/usr/local/bin/$pair"
done
install -m 755 app/src/main/assets/bwrap-shim.sh "$stage/usr/local/bin/bwrap"
node guest/extract-btop.mjs app/src/main/kotlin/dev/omalauncher/theme/GuestThemeConfig.kt "$stage/usr/local/bin/btop"
chmod 755 "$stage/usr/local/bin/btop"
install -m 755 app/src/main/assets/timemachine "$stage/root/.local/share/omalauncher-timemachine/tm"
install -m 644 app/src/main/assets/debian-swirl.svg "$stage/root/.local/share/omalauncher/debian-swirl.svg"
install -m 644 guest/copyright "$stage/usr/share/doc/debai-guest/copyright"
sed "s/@VERSION@/$version/" guest/control > "$stage/DEBIAN/control"
chmod 755 "$stage" "$stage/DEBIAN"
dpkg-deb --build --root-owner-group "$stage" "$out"
echo "$out"
