#!/usr/bin/env bash
set -euo pipefail
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
tar --sort=name --numeric-owner --acls --xattrs --xattrs-include='*' --xattrs-exclude=security.selinux --pax-option=delete=atime,delete=ctime -C "$1" -czf "$2" .
tar --numeric-owner --same-permissions --acls --xattrs --xattrs-include='*' --xattrs-exclude=security.selinux -C "$stage" -xzf "$2"
python3 "$(dirname "$0")/rootfs-metadata.py" "$1" "$stage" "$2"
