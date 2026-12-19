import os
import stat
import sys
import tarfile


def inventory(root):
    entries = {}
    links = {}
    def visit(name):
        path = os.path.join(root, name)
        info = os.lstat(path)
        key = (info.st_dev, info.st_ino)
        link = links.setdefault(key, name) if stat.S_ISREG(info.st_mode) else None
        attrs = {k: os.getxattr(path, k, follow_symlinks=False)
                 for k in os.listxattr(path, follow_symlinks=False)}
        if root == sys.argv[1]:
            attrs.pop("security.selinux", None)
        entries[name] = (info.st_uid, info.st_gid, info.st_mode, info.st_rdev,
                         os.readlink(path) if stat.S_ISLNK(info.st_mode) else link, attrs)
        if stat.S_ISDIR(info.st_mode):
            for child in sorted(os.listdir(path)):
                visit(os.path.join(name, child))
    visit("")
    return entries


if len(sys.argv) == 4:
    with tarfile.open(sys.argv[3]) as archive:
        for entry in archive:
            if "SCHILY.xattr.security.selinux" in entry.pax_headers:
                sys.exit("SELinux label in archive: " + entry.name)
left, right = map(inventory, sys.argv[1:3])
for path in sorted(left.keys() | right.keys()):
    if left.get(path) != right.get(path):
        sys.exit(f"Metadata mismatch {path!r}: {left.get(path)!r} != {right.get(path)!r}")
print(f"Verified {len(left)} entries")
