#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""S1-ter R2: verify MANIFEST / ALPM inventory consistency and E1/E2/E3 closure.

This tool is fixture-driven (no pacman, no network). It validates package
inventory grammar (LC_ALL=C byte/order rules), compares A/B/C/manifest sets,
and classifies version replacements across E1/E2/E3 replay states.

Exit codes: 0 ok, 2 usage/input error, 1 verification failure.
"""
from __future__ import annotations

import argparse
import os
import re
import sys
from pathlib import Path

ALLOWED_REPOS = {"omamobile", "omarchy", "core", "extra", "alarm", "aur"}
NAME_RE = re.compile(r"^[A-Za-z0-9@._+][A-Za-z0-9@._+-]*$")
VER_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9:+.~_+-]*$")


def vercmp(a: str, b: str) -> int:
    """Pacman/libalpm-like version comparison (minimal, deterministic).

    Returns -1/0/1. This is a local classifier aid; authoritative comparison
    under qualification remains libalpm/vercmp on target artifacts.
    """
    def split_epoch(v: str) -> tuple[int, str]:
        if ":" in v:
            e, rest = v.split(":", 1)
            if e.isdigit():
                return int(e), rest
        return 0, v

    def split_rel(v: str) -> tuple[str, str | None]:
        if "-" in v:
            ver, rel = v.rsplit("-", 1)
            return ver, rel
        return v, None

    def cmp_part(x: str | None, y: str | None) -> int:
        if x is None and y is None:
            return 0
        if x is None:
            return -1
        if y is None:
            return 1
        i = j = 0
        while i < len(x) or j < len(y):
            while i < len(x) and not x[i].isalnum():
                i += 1
            while j < len(y) and not y[j].isalnum():
                j += 1
            if i == len(x) and j == len(y):
                return 0
            # alpha segments compare before digit segments (pacman rule)
            if (i < len(x) and x[i].isalpha()) != (j < len(y) and y[j].isalpha()):
                return -1 if (i < len(x) and x[i].isalpha()) else 1
            if i < len(x) and x[i].isalpha():
                i2 = i
                while i2 < len(x) and x[i2].isalpha():
                    i2 += 1
                j2 = j
                while j2 < len(y) and y[j2].isalpha():
                    j2 += 1
                sx, sy = x[i:i2], y[j:j2]
                if sx != sy:
                    return -1 if sx < sy else 1
                i, j = i2, j2
            else:
                i2 = i
                while i2 < len(x) and x[i2].isdigit():
                    i2 += 1
                j2 = j
                while j2 < len(y) and y[j2].isdigit():
                    j2 += 1
                sx, sy = x[i:i2].lstrip("0"), y[j:j2].lstrip("0")
                if len(sx) != len(sy):
                    return -1 if len(sx) < len(sy) else 1
                if sx != sy:
                    return -1 if sx < sy else 1
                i, j = i2, j2
        return 0

    ea, ra = split_epoch(a)
    eb, rb = split_epoch(b)
    if ea != eb:
        return -1 if ea < eb else 1
    va, rela = split_rel(ra)
    vb, relb = split_rel(rb)
    c = cmp_part(va, vb)
    if c != 0:
        return c
    return cmp_part(rela, relb)


def die(msg: str, code: int = 2) -> "None":
    print(f"error: {msg}", file=sys.stderr)
    raise SystemExit(code)


def read_lines(path: Path) -> list[str]:
    try:
        data = path.read_bytes()
    except OSError as e:
        die(f"{path}: {e}")
    if b"\r" in data:
        die(f"{path}: CR/CRLF not allowed")
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as e:
        die(f"{path}: invalid UTF-8: {e}")
    if text == "":
        return []
    # preserve final-line-no-newline as error for strict manifests/lists
    return text.split("\n")


def require_final_newline(path: Path) -> list[str]:
    data = path.read_bytes()
    if not data.endswith(b"\n"):
        die(f"{path}: missing final newline")
    lines = read_lines(path)
    # split('\n') on newline-terminated file gives a trailing empty string
    if lines and lines[-1] == "":
        lines = lines[:-1]
    return lines


def is_c_sorted(items: list[str]) -> bool:
    b = [x.encode("utf-8") for x in items]
    return b == sorted(b)


def parse_name_version_lines(path: Path, label: str) -> dict[str, str]:
    lines = require_final_newline(path)
    out: dict[str, str] = {}
    rendered: list[str] = []
    for i, line in enumerate(lines, 1):
        if line == "":
            die(f"{path}:{i}: empty line in {label}")
        if any(ord(c) < 0x20 or ord(c) == 0x7F for c in line):
            die(f"{path}:{i}: control character in {label}")
        if line != line.strip(" ") or "\t" in line or "  " in line:
            die(f"{path}:{i}: malformed whitespace in {label}")
        parts = line.split(" ")
        if len(parts) != 2:
            die(f"{path}:{i}: expected 'name version' in {label}")
        name, ver = parts
        validate_name_version(path, i, name, ver, label)
        if name in out:
            die(f"{path}:{i}: duplicate package name {name!r} in {label}")
        out[name] = ver
        rendered.append(line)
    if not is_c_sorted(rendered):
        die(f"{path}: {label} is not LC_ALL=C sorted")
    if not out:
        die(f"{path}: {label} is empty")
    return out


def validate_name_version(path: Path, i: int, name: str, ver: str, label: str) -> None:
    if not NAME_RE.fullmatch(name):
        die(f"{path}:{i}: invalid package name {name!r} in {label}")
    if not VER_RE.fullmatch(ver):
        die(f"{path}:{i}: invalid package version {ver!r} in {label}")


def parse_sync_list(path: Path) -> tuple[dict[str, str], dict[str, str]]:
    """Return (name->version, name->repo) from pacman -Sl style lines."""
    lines = require_final_newline(path)
    ver: dict[str, str] = {}
    repo: dict[str, str] = {}
    rendered: list[str] = []
    for i, line in enumerate(lines, 1):
        if line == "":
            die(f"{path}:{i}: empty line in sync list")
        if any(ord(c) < 0x20 or ord(c) == 0x7F for c in line):
            die(f"{path}:{i}: control character in sync list")
        if "\t" in line or line != line.strip(" ") or "  " in line:
            die(f"{path}:{i}: malformed whitespace in sync list")
        parts = line.split(" ")
        if len(parts) < 3:
            die(f"{path}:{i}: expected 'repo name version [status]' in sync list")
        r, name, v = parts[0], parts[1], parts[2]
        if r not in ALLOWED_REPOS:
            die(f"{path}:{i}: unknown repo {r!r} in sync list")
        validate_name_version(path, i, name, v, "sync list")
        if name in ver:
            die(f"{path}:{i}: duplicate package name {name!r} in sync list (first repo={repo[name]!r}, second={r!r})")
        ver[name] = v
        repo[name] = r
        rendered.append(line)
    if not is_c_sorted(rendered):
        die(f"{path}: sync list is not LC_ALL=C sorted")
    if not ver:
        die(f"{path}: sync list is empty")
    return ver, repo


def parse_local_db(local_db: Path) -> dict[str, str]:
    if not local_db.is_dir():
        die(f"{local_db}: local db directory not found")
    out: dict[str, str] = {}
    entries = sorted(local_db.iterdir())
    for entry in entries:
        if not entry.is_dir():
            continue
        desc = entry / "desc"
        if not desc.is_file():
            die(f"{desc}: missing desc")
        name = ver = None
        name_count = ver_count = 0
        lines = require_final_newline(desc)
        k = None
        for i, line in enumerate(lines, 1):
            if re.fullmatch(r"%[A-Z0-9_]+%", line):
                k = line
                continue
            if line == "":
                k = None
                continue
            if k is None:
                die(f"{desc}:{i}: value outside a %FIELD% section")
            if k == "%NAME%":
                name_count += 1
                if name_count > 1:
                    die(f"{desc}:{i}: duplicate %NAME%")
                name = line
            elif k == "%VERSION%":
                ver_count += 1
                if ver_count > 1:
                    die(f"{desc}:{i}: duplicate %VERSION%")
                ver = line
            # other fields: value accepted but not interpreted
        if not name or not ver:
            die(f"{desc}: missing %NAME% or %VERSION%")
        validate_name_version(desc, 1, name, ver, "local db")
        # directory should start with name-version; strict check
        if not entry.name.startswith(name + "-"):
            die(f"{desc}: directory/name mismatch ({entry.name} vs {name})")
        if name in out:
            die(f"{desc}: duplicate package name {name!r} in local db")
        out[name] = ver
    if not out:
        die(f"{local_db}: local db is empty")
    return out


def parse_manifest(path: Path) -> tuple[dict[str, str], dict[str, str]]:
    """Return (name->version, name->repo) from manifest package body."""
    lines = require_final_newline(path)
    try:
        start = lines.index("# packages (name version repository)")
    except ValueError:
        die(f"{path}: missing '# packages (name version repository)' section")
    if lines.count("# packages (name version repository)") != 1:
        die(f"{path}: duplicate packages section")
    body = lines[start + 1:]
    ver: dict[str, str] = {}
    repo: dict[str, str] = {}
    for off, line in enumerate(body, start + 2):
        if line == "":
            die(f"{path}:{off}: empty line in manifest package body")
        if line.startswith("#"):
            die(f"{path}:{off}: unexpected comment in manifest package body")
        if any(ord(c) < 0x20 or ord(c) == 0x7F for c in line):
            die(f"{path}:{off}: control character in manifest package body")
        if "\t" in line or line != line.strip(" ") or "  " in line:
            die(f"{path}:{off}: malformed whitespace in manifest package body")
        parts = line.split(" ")
        if len(parts) != 3:
            die(f"{path}:{off}: expected 'name version repository'")
        name, v, r = parts
        validate_name_version(path, off, name, v, "manifest")
        if r not in ALLOWED_REPOS:
            die(f"{path}:{off}: unknown repository {r!r} (local not allowed)")
        if name in ver:
            die(f"{path}:{off}: duplicate package name {name!r} in manifest")
        ver[name] = v
        repo[name] = r
    if not ver:
        die(f"{path}: manifest package body is empty")
    # determinism check: body must be byte-sorted by full line (LC_ALL=C)
    rendered = [f"{n} {ver[n]} {repo[n]}" for n in ver]
    if not is_c_sorted(rendered):
        die(f"{path}: manifest package body is not LC_ALL=C sorted")
    return ver, repo


def compare_maps(a: dict[str, str], b: dict[str, str], aname: str, bname: str) -> list[str]:
    errs: list[str] = []
    akeys = sorted(a)
    bkeys = sorted(b)
    for n in akeys:
        if n not in b:
            errs.append(f"missing in {bname}: {n} {a[n]}")
        elif a[n] != b[n]:
            errs.append(f"version mismatch {n}: {aname}={a[n]} {bname}={b[n]}")
    for n in bkeys:
        if n not in a:
            errs.append(f"extra in {bname}: {n} {b[n]}")
    return errs


def load_e(path: Path) -> dict[str, str]:
    return parse_name_version_lines(path, f"E state {path.name}")


def classify_replacements(e1: dict[str, str], e2: dict[str, str], label: str) -> list[str]:
    out: list[str] = []
    for name in sorted(set(e1) & set(e2)):
        if e1[name] != e2[name]:
            c = vercmp(e1[name], e2[name])
            if c < 0:
                kind = "upgrade"
            elif c > 0:
                kind = "downgrade"
            else:
                kind = "version-string-diff-same-vercmp (needs manual review)"
            out.append(
                f"{label} {name}: {e1[name]} -> {e2[name]} [{kind}; repo-origin=indeterminable-from-E-state]"
            )
    return out


def compare_e_states(e1: dict[str, str], e2: dict[str, str], e3: dict[str, str], a: dict[str, str]) -> list[str]:
    errs: list[str] = []
    # E must be final state I3
    errs.extend(compare_maps(a, e3, "A", "E3(final)"))
    # report replacements deterministically
    for line in classify_replacements(e1, e2, "E1->E2"):
        print(f"replacement: {line}")
    for line in classify_replacements(e2, e3, "E2->E3"):
        print(f"replacement: {line}")
    for line in classify_replacements(e1, e3, "E1->E3"):
        pass  # included via steps; final authority is E3
    # packages disappearing then reappearing would be visible in maps; detect explicit removals
    for name in sorted(set(e1) - set(e2)):
        print(f"removed: E1->E2 {name} {e1[name]}")
    for name in sorted(set(e2) - set(e3)):
        print(f"removed: E2->E3 {name} {e2[name]}")
    for name in sorted(set(e2) - set(e1)):
        print(f"added: E1->E2 {name} {e2[name]}")
    for name in sorted(set(e3) - set(e2)):
        print(f"added: E2->E3 {name} {e3[name]}")
    return errs


def main(argv: list[str]) -> int:
    p = argparse.ArgumentParser(prog="verify-alpm-manifest.py")
    p.add_argument("--manifest", type=Path)
    p.add_argument("--pacman-q", type=Path, help="A: pacman -Q output (name version)")
    p.add_argument("--local-db", type=Path, help="B: /var/lib/pacman/local directory")
    p.add_argument("--sync-list", type=Path, help="C: pacman -Sl output")
    p.add_argument("--e1", type=Path, help="E1 state (name version)")
    p.add_argument("--e2", type=Path, help="E2 state (name version)")
    p.add_argument("--e3", type=Path, help="E3/final state (name version)")
    p.add_argument("--strict-repo", action="store_true", help="require manifest repo to match sync-list repo")
    args = p.parse_args(argv)

    if not any([args.manifest, args.pacman_q, args.local_db, args.sync_list, args.e1, args.e2, args.e3]):
        die("no inputs provided")

    errs: list[str] = []
    a = b = cver = mver = None
    crepo = mrepo = None

    if args.pacman_q:
        a = parse_name_version_lines(args.pacman_q, "A/pacman -Q")
        print(f"ok: A packages={len(a)}")
    if args.local_db:
        b = parse_local_db(args.local_db)
        print(f"ok: B packages={len(b)}")
    if args.sync_list:
        cver, crepo = parse_sync_list(args.sync_list)
        print(f"ok: C packages={len(cver)}")
    if args.manifest:
        mver, mrepo = parse_manifest(args.manifest)
        print(f"ok: manifest packages={len(mver)}")

    if a is not None and b is not None:
        errs.extend(compare_maps(a, b, "A", "B"))
    if a is not None and mver is not None:
        errs.extend(compare_maps(a, mver, "A", "manifest"))
    if b is not None and mver is not None:
        errs.extend(compare_maps(b, mver, "B", "manifest"))
    if a is not None and cver is not None:
        # C may contain more packages than installed; compare installed subset presence/version
        for name in sorted(a):
            if name not in cver:
                errs.append(f"installed package missing in sync list C: {name} {a[name]}")
            elif cver[name] != a[name]:
                errs.append(f"version mismatch A/C {name}: A={a[name]} C={cver[name]}")
    if args.strict_repo and crepo is not None and mrepo is not None:
        for name in sorted(mrepo):
            if name not in crepo:
                errs.append(f"manifest package missing in sync list C: {name}")
            elif crepo[name] != mrepo[name]:
                errs.append(f"repo mismatch {name}: manifest={mrepo[name]} sync={crepo[name]}")

    e1 = e2 = e3 = None
    if args.e1:
        e1 = load_e(args.e1)
        print(f"ok: E1 packages={len(e1)}")
    if args.e2:
        e2 = load_e(args.e2)
        print(f"ok: E2 packages={len(e2)}")
    if args.e3:
        e3 = load_e(args.e3)
        print(f"ok: E3 packages={len(e3)}")
    if any(x is not None for x in (e1, e2, e3)):
        if not all(x is not None for x in (e1, e2, e3, a)):
            die("E1/E2/E3 comparison requires --e1 --e2 --e3 and --pacman-q (A)")
        errs.extend(compare_e_states(e1, e2, e3, a))

    if errs:
        for e in errs:
            print(f"FAIL: {e}")
        print(f"FAIL: {len(errs)} issue(s)")
        return 1
    print("ok: verification passed")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main(sys.argv[1:]))
    except BrokenPipeError:
        # explicit non-masked failure mode for pipe misuse
        print("error: broken pipe", file=sys.stderr)
        raise SystemExit(2)
