#!/usr/bin/env bash
set -euo pipefail
dir=$(realpath "${1:?directory of validated artifacts}")
version=${2:?integer UML release number}
key=$(realpath "${3:?path to the private UML signing key}")
[[ "$version" =~ ^[1-9][0-9]{0,8}$ ]] || exit 1
public=$(openssl pkey -in "$key" -pubout -outform DER | base64 -w0)
grep -Fqx "private const val KEY = \"$public\"" \
  "$(dirname "$0")/../app/src/main/kotlin/dev/omalauncher/ui/settings/UmlDisk.kt"
cd "$dir"
test ! -e uml.manifest.sig
image=debian-trixie-arm64.ext4.gz
scratch=$(mktemp -d .uml-sign.XXXXXXXX)
trap 'rm -rf -- "$scratch"' EXIT
read -r profile build size hash rawsize rawhash extra < uml.manifest
[[ "$profile" == uml1-arm64-trixie && -n "$build" && -z "$extra" ]]
[[ "$size" == "$(stat -c %s "$image")" && "$rawsize" == 1073741824 ]]
[[ "$hash" =~ ^[0-9a-f]{64}$ && "$rawhash" =~ ^[0-9a-f]{64}$ ]]
echo "$hash  $image" | sha256sum -c -
gzip -dc "$image" > "$scratch/disk"
[[ "$rawsize" == "$(stat -c %s "$scratch/disk")" ]]
echo "$rawhash  $scratch/disk" | sha256sum -c -
e2fsck -fn "$scratch/disk"
printf '%s %s %s %s %s %s\n' "$profile" "$version" "$size" "$hash" "$rawsize" "$rawhash" > "$scratch/manifest"
openssl dgst -sha256 -sign "$key" -out "$scratch/signature" "$scratch/manifest"
openssl dgst -sha256 -verify <(openssl pkey -in "$key" -pubout) -signature "$scratch/signature" "$scratch/manifest"
mv "$scratch/manifest" uml.manifest
mv "$scratch/signature" uml.manifest.sig
