# Backend15 experimental storage and Debian metadata

Backend15 (e4cbe65f) is the experimental device baseline for the checks below. PRoot stays the default.
No change to the installed disk, distribution channel, agents or signing policy
is required to build these artifacts.

## Fresh images

Forcing tar owners to zero lost Debian account IDs. The build now records
numeric IDs and compares the build tree with a restored archive, then the
UML staging tree with ext4 mounted read-only without journal replay. The
UML staging exclusions (devices, host keys and provisioning policies) remain
intentional. The checks cover mode bits, link targets and regular file link
groups, device IDs and raw attributes including ACLs and capabilities.
Only security.selinux is excluded from transfer. Run scripts/test-rootfs-metadata.sh
as real root on a disposable Linux runner with mount privileges, ACL, attr,
libcap tools and e2fsprogs. PRoot emulation cannot certify ownership or
host labels. CI requires actual non-root IDs. Existing PRoot extraction stays
unchanged. Building a new image does not publish or migrate it.

## Legacy images

On a disposable copy inside Debian, run guest/uml/repair-man-v1 --audit,
inspect the result and use --apply only for the known root-owned 0755
/var/cache/man directory. The opt-in migration checks dpkg overrides,
does not recurse and makes no further change on repeat. It cannot infer
other lost owners. Review descendants separately before running mandb.

Growth requires a stopped guest and exclusive lock. Reserve the requested
size plus the current size and 256 MiB free on Android. A private sparse
clone boots read-only (ubd0r, ro, noload) to check block and mount flags,
e2fsck and resize2fs. If needed, only that clone boots writable for IPv4
APT with temporary lists and DNS. It needs guest RAM, free disk space and
working signed repositories. No network is configured for healthy tools.
After clean shutdown a second sparse copy grows offline with filesystem
checks before and after resize. A SHA-256 verified backup of the original
precedes atomic replacement and directory sync. On interruption inspect
debian13.growing and uml-tools-*.ext4 offline before retrying. Never promote
unverified temporary files. A failure after rename can leave the new image
active with its backup retained.

## Galaxy S24+ scope

Android ART harness with Backend14 native libraries, isolated copies only.
2 to 4 GiB without APT and 768 MiB to 2 GiB with automatic installation
passed lock, backup digest and clean ext4 checks. An initial APT space
failure left the input digest unchanged. These checks do not certify a
fresh install, the complete settings UI, PRoot ownership, forced power loss
or persistence across subsequent device reboots.

## Installed APK validation on the Galaxy S24+

The owner subsequently installed e4cbe65f and confirmed working Ghostty,
two terminals with the same boot_id and a different boot_id after a full
stop and restart. /root/backend15-test.txt retained Backend15_OK. Debian
kept its 2 GiB disk and e2fsprogs, /var/cache/man was man:man, dpkg --audit
was clean and dbp doctor passed 8/8. This supersedes Backend14 for those
scenarios. It does not establish that the optional migration ran.
