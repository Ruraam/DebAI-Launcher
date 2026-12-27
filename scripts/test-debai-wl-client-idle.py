#!/usr/bin/env python3
import os
import socket
import struct
import subprocess
import sys
import tempfile
import time
from pathlib import Path


SHIM = r"""
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/socket.h>

static ssize_t (*real_recvmsg)(int, struct msghdr *, int);
static int injected;

ssize_t recvmsg(int fd, struct msghdr *msg, int flags) {
    if (!real_recvmsg) real_recvmsg = dlsym(RTLD_NEXT, "recvmsg");
    const char *marker = getenv("DEBAI_WL_TEST_EAGAIN_MARKER");
    if (!injected && marker && *marker) {
        injected = 1;
        FILE *f = fopen(marker, "w");
        if (f) {
            fputs("injected\n", f);
            fclose(f);
        }
        errno = EAGAIN;
        return -1;
    }
    return real_recvmsg(fd, msg, flags);
}
"""


def read_exact(sock, size):
    data = bytearray()
    while len(data) < size:
        part = sock.recv(size - len(data))
        if not part:
            raise RuntimeError("Wayland socket closed before a complete event")
        data.extend(part)
    return bytes(data)


def get_registry(sock, label):
    sock.sendall(struct.pack("<III", 1, (12 << 16) | 1, 2))
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        header = read_exact(sock, 8)
        object_id, word = struct.unpack("<II", header)
        size, opcode = word >> 16, word & 0xffff
        if size < 8:
            raise RuntimeError(f"{label}: invalid Wayland event size {size}")
        body = read_exact(sock, size - 8)
        if object_id == 2 and opcode == 0:
            if len(body) < 12:
                raise RuntimeError(f"{label}: truncated wl_registry.global")
            name = struct.unpack_from("<I", body, 0)[0]
            string_size = struct.unpack_from("<I", body, 4)[0]
            if string_size < 1 or 8 + string_size + 4 > len(body):
                raise RuntimeError(f"{label}: malformed wl_registry.global string")
            interface = body[8:8 + string_size].split(b"\0", 1)[0].decode()
            version = struct.unpack_from("<I", body, 8 + ((string_size + 3) & ~3))[0]
            print(f"PASS {label}: get_registry global name={name} interface={interface} version={version}", flush=True)
            return
    raise RuntimeError(f"{label}: no wl_registry.global received within 5 seconds")


def connect_and_query(path, label):
    sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    sock.settimeout(5)
    sock.connect(path)
    get_registry(sock, label)
    return sock


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 scripts/test-debai-wl-client-idle.py <idle-seconds>")
    idle_seconds = int(sys.argv[1])
    if idle_seconds < 600:
        raise SystemExit("idle-seconds must be at least 600 to cover the required 10-minute idle test")

    root = Path(__file__).resolve().parents[1]
    source = root / "guest/debai-wl/agent.c"
    include = root / "guest/debai-wl"
    with tempfile.TemporaryDirectory(prefix="debai-wl-client-test-") as tmp:
        tmp = Path(tmp)
        agent = tmp / "agent"
        shim = tmp / "eagain.so"
        marker = tmp / "eagain.marker"
        wayland = str(tmp / "wayland-0")
        capture = str(tmp / "capture")

        subprocess.run(["gcc", "-O2", "-Wall", "-Wextra", "-I", str(include),
                        "-o", str(agent), str(source)], check=True)
        shim_source = tmp / "eagain.c"
        shim_source.write_text(SHIM)
        subprocess.run(["gcc", "-shared", "-fPIC", "-Wall", "-Wextra",
                        "-o", str(shim), str(shim_source), "-ldl"], check=True)

        env = os.environ.copy()
        env["LD_PRELOAD"] = str(shim)
        env["DEBAI_WL_TEST_EAGAIN_MARKER"] = str(marker)
        log = (tmp / "agent.log").open("w")
        process = subprocess.Popen([str(agent), wayland, capture, "-"], env=env,
                                   stdout=subprocess.DEVNULL, stderr=log)
        try:
            deadline = time.monotonic() + 5
            while not os.path.exists(wayland):
                if process.poll() is not None:
                    raise RuntimeError(f"agent exited early with status {process.returncode}")
                if time.monotonic() >= deadline:
                    raise RuntimeError("agent did not create its Wayland socket")
                time.sleep(0.01)

            first = connect_and_query(wayland, "immediate-client")
            second = connect_and_query(wayland, "second-client-while-first-open")
            first.close()
            second.close()

            for delay, label in ((60, "after-60s-idle"), (idle_seconds, f"after-{idle_seconds}s-idle")):
                print(f"WAIT {delay}s idle before {label}", flush=True)
                time.sleep(delay)
                client = connect_and_query(wayland, label)
                client.close()

            if not marker.exists():
                raise RuntimeError("the deterministic EAGAIN injection was not exercised")
            print("PASS recvmsg EAGAIN injection preserved the client until get_registry", flush=True)
            print("PASS all Wayland client acceptance and idle checks", flush=True)
        finally:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
            log.close()
            if process.returncode not in (0, -15):
                print((tmp / "agent.log").read_text(), file=sys.stderr)
                raise RuntimeError(f"agent exited with status {process.returncode}")


if __name__ == "__main__":
    main()
