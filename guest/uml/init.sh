#!/bin/sh
# SPDX-License-Identifier: MIT
set -eu

mount_once() {
    if mountpoint -q "$2"; then
        grep -q " $2 $1 " /proc/self/mounts
    else
        mount -t "$1" -o "$3" "$1" "$2"
    fi
}

link_device() {
    if [ "$(readlink "$2" || :)" != "$1" ]; then
        if [ -e "$2" ] && [ ! -L "$2" ]; then
            echo "Unexpected device at $2" >&2
            exit 1
        fi
        ln -sfnT "$1" "$2"
    fi
}

test -d /proc/self/fd
grep -q ' /dev devtmpfs ' /proc/self/mounts
mkdir -p /dev/pts /dev/shm /run/user/0
mount_once devpts /dev/pts nosuid,noexec,gid=5,mode=0620,ptmxmode=0666
mount_once tmpfs /dev/shm nosuid,nodev,mode=1777
mount_once tmpfs /run/user/0 nosuid,nodev,mode=0700
chmod 1777 /dev/shm
chmod 0700 /run/user/0
if [ ! -c /dev/ptmx ] || [ -L /dev/ptmx ]; then
    link_device pts/ptmx /dev/ptmx
fi
test -c /dev/ptmx
link_device /proc/self/fd /dev/fd
link_device /proc/self/fd/0 /dev/stdin
link_device /proc/self/fd/1 /dev/stdout
link_device /proc/self/fd/2 /dev/stderr
if command -v ip >/dev/null 2>&1; then
    ip link set lo up
if [ -e /dev/fuse ]; then
    chmod 666 /dev/fuse
fi
else
    perl -MSocket -e '
        socket(my $s, AF_INET, SOCK_DGRAM, 0) or die $!;
        my $req = pack("a16x24", "lo");
        ioctl($s, 0x8913, $req) or die $!;
        substr($req, 16, 2) = pack("S", unpack("S", substr($req, 16, 2)) | 1);
        ioctl($s, 0x8914, $req) or die $!;
    '
fi
if [ ! -L /etc/hosts ] && { [ ! -e /etc/hosts ] || [ -f /etc/hosts ]; }; then
    if ! grep -Eq '^[^#]*[[:space:]]localhost([[:space:]#]|$)' /etc/hosts 2>/dev/null; then
        printf '\n127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n' >> /etc/hosts
    fi
fi
