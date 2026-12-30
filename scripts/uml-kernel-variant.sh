#!/bin/sh
set -eu
variant=${1:?K0 K1 K2 K3 K4 K5 M1}
tree=${2:-.}
here=$(cd "$(dirname "$0")" && pwd)
cd "$tree"
case "$variant" in
  K1) patch -p1 < "$here/../patches/uml/cpu-accounting.patch" ;;
  K1bis|K2|K3|K4|K5|M1) patch -p1 < "$here/../patches/uml/cpu-accounting-k1bis.patch" ;;
esac
case "$variant" in
  K2|K3|K4|K5|M1)
    scripts/config --enable NAMESPACES --enable USER_NS --enable PID_NS --enable NET_NS --enable IPC_NS --enable UTS_NS \
      --enable CGROUPS --enable SECCOMP --enable SECCOMP_FILTER --enable FUSE_FS --enable SQUASHFS --enable SQUASHFS_XATTR \
      --enable SQUASHFS_ZLIB --enable SQUASHFS_ZSTD --enable SQUASHFS_XZ --enable SQUASHFS_LZ4 --enable SQUASHFS_LZO \
      --enable OVERLAY_FS --enable BLK_DEV_LOOP --enable MEMCG --enable CGROUP_PIDS --enable CPUSETS
    ;;
esac
case "$variant" in
  K3|K4|K5|M1) scripts/config --enable SMP --set-val NR_CPUS 4 ;;
esac
case "$variant" in
  K4) scripts/config --disable PREEMPT_VOLUNTARY --enable PREEMPT ;;
  K5|M1)
    git apply --check "$here/../patches/uml/debai-wl-g1.patch"
    git apply "$here/../patches/uml/debai-wl-g1.patch"
    scripts/config --enable VIRTIO_UML --enable VIRTIO_DEBAI_WL
    ;;
esac
make ARCH=um SUBARCH=arm64 LLVM=1 olddefconfig
