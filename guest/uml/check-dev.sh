#!/bin/bash
# SPDX-License-Identifier: MIT
set -eu
for pair in fd:fd stdin:fd/0 stdout:fd/1 stderr:fd/2; do
    test "$(readlink "/dev/${pair%:*}")" = "/proc/self/${pair#*:}"
done
test "$(cat <(printf input))" = input
tmp=$(mktemp /dev/shm/debai-check.XXXXXXXX)
trap 'rm -f "$tmp"' EXIT
printf output > >(cat > "$tmp")
wait "$!"
test "$(cat "$tmp")" = output
echo UML_PROCESS_SUBSTITUTION_OK
test "$(stat -fc %T /dev/shm)" = tmpfs
test "$(stat -c %a /dev/shm)" = 1777
test "$(stat -Lc %t:%T:%a /dev/ptmx)" = 5:2:666
test "$(stat -fc %T /dev/pts)" = devpts
test "$(stat -c %a /run/user/0)" = 700
test "$(getent group tty | cut -d: -f3)" = 5
test -c /dev/null && test -c /dev/zero && test -c /dev/urandom || exit 1
test -d /sys/class/tty
test "$(( $(cat /sys/class/net/lo/flags) & 1 ))" = 1
getent hosts localhost >/dev/null
test -r /etc/debian_version
test -x /bin/bash
test "$(id -u)" = 0
timeout 8 script -qec '
    set -e
    test -t 0
    test -t 1
    test -t 2
    test "$(stat -c %u:%g:%a "$(tty)")" = "0:5:620"
    stty rows 31 cols 91
    test "$(stty size)" = "31 91"
' /dev/null </dev/null
echo UML_DEV_CHECK_OK
