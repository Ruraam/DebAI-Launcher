#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""S1-ter R3: validate an ALPM mtree file per the S1-ter v5 profile.

This is a fixture/local checker (no package install, no image build). It
follows the v5 operational order: read bytes -> decompress (gzip) -> split
lines -> structural validation -> lexical token split -> #XX decode ->
inherit /set,/unset -> type validation -> path normalization.

Exit codes: 0 ok, 2 usage/input error, 1 verification failure.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import io
import re
import sys
from pathlib import Path

KNOWN_ATTRS = {"type", "uid", "gid", "mode", "size", "time", "sha256digest", "md5digest", "link", "flags", "nlink", "uname", "gname"}
KNOWN_TYPES = {"file", "dir", "link", "fifo", "block", "char", "socket"}
HEX2 = re.compile(r"^[0-9A-Fa-f]{2}$")


def die(msg: str, code: int = 2) -> "None":
    print(f"error: {msg}", file=sys.stderr)
    raise SystemExit(code)


def read_mtree_lines(path: Path) -> list[str]:
    data = path.read_bytes()
    if data.startswith(b"\x1f\x8b"):
        try:
            data = gzip.decompress(data)
        except OSError as e:
            die(f"{path}: gzip decompression failed: {e}")
    else:
        die(f"{path}: expected gzip-compressed ALPM mtree")
    if b"\r" in data:
        die(f"{path}: CR not allowed")
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as e:
        die(f"{path}: invalid UTF-8: {e}")
    # v5: tolerate a single final newline only; reject other empty lines.
    if text == "":
        die(f"{path}: empty mtree")
    if text.endswith("\n"):
        text = text[:-1]
    lines = text.split("\n")
    for i, line in enumerate(lines, 1):
        if line == "" :
            die(f"{path}:{i}: empty line (S1 profile forbids blank lines)")
    return lines


def decode_hash_escapes(s: str, *, where: str) -> bytes:
    out = bytearray()
    i = 0
    while i < len(s):
        c = s[i]
        if c == "#":
            if i + 2 >= len(s):
                die(f"{where}: invalid # escape")
            h = s[i + 1:i + 3]
            if not HEX2.fullmatch(h):
                die(f"{where}: invalid #XX escape")
            b = int(h, 16)
            if b == 0x00:
                die(f"{where}: NUL byte in escaped value")
            if b < 0x20 or b == 0x7F:
                die(f"{where}: control byte in escaped value")
            out.append(b)
            i += 3
        elif c == "\\":
            # S1 profile: backslash is literal, not an escape introducer.
            out.extend(c.encode("utf-8"))
            i += 1
        else:
            o = c.encode("utf-8")
            for b in o:
                if b < 0x20 or b == 0x7F:
                    die(f"{where}: control byte")
            out.extend(o)
            i += 1
    return bytes(out)


def normalize_path(raw: str, *, where: str) -> tuple[str, bool]:
    decoded = decode_hash_escapes(raw, where=where)
    try:
        s = decoded.decode("utf-8")
    except UnicodeDecodeError as e:
        die(f"{where}: path is not UTF-8 after #XX decoding: {e}")
    if s == "":
        die(f"{where}: empty path")
    if "\x00" in s:
        die(f"{where}: NUL in path")
    if s == ".":
        return ".", False
    if not s.startswith("./"):
        die(f"{where}: path must start with './': {raw!r}")
    rest = s[2:]
    if rest == "":
        return ".", False
    if rest.startswith("/"):
        die(f"{where}: absolute path after normalization")
    had_trailing_slash = rest.endswith("/")
    if had_trailing_slash:
        rest = rest[:-1]
    if rest == "":
        return ".", had_trailing_slash
    parts = rest.split("/")
    if any(p == "" for p in parts):
        die(f"{where}: empty path component")
    if any(p in (".", "..") for p in parts):
        die(f"{where}: forbidden path component")
    canon = "./" + "/".join(parts)
    return canon, had_trailing_slash


def parse_attr(token: str, *, where: str) -> tuple[str, str]:
    if "=" not in token:
        die(f"{where}: malformed attribute token {token!r}")
    k, v = token.split("=", 1)
    if not k:
        die(f"{where}: empty attribute name")
    if v == "":
        die(f"{where}: empty value for attribute {k}")
    return k, v


def validate_known_attr(k: str, v: str, *, where: str) -> None:
    if k == "type":
        if v not in KNOWN_TYPES:
            die(f"{where}: unknown type {v!r}")
    elif k in ("uid", "gid", "size", "nlink"):
        if not re.fullmatch(r"[0-9]+", v):
            die(f"{where}: invalid integer for {k}")
    elif k == "mode":
        # v5 profile: 3-4 octal digits; other forms are [à vérifier sous GO].
        if not re.fullmatch(r"[0-7]{3,4}", v):
            die(f"{where}: invalid mode {v!r}")
    elif k == "time":
        if not re.fullmatch(r"[0-9]+(\.[0-9]+)?", v):
            die(f"{where}: invalid time {v!r}")
    elif k == "sha256digest":
        if not re.fullmatch(r"[0-9A-Fa-f]{64}", v):
            die(f"{where}: invalid sha256digest")
    elif k == "md5digest":
        if not re.fullmatch(r"[0-9A-Fa-f]{32}", v):
            die(f"{where}: invalid md5digest")
    elif k == "link":
        decode_hash_escapes(v, where=where + " link")
        # link target may be absolute or contain ..; no path-component rejection
    elif k == "flags":
        if not v:
            die(f"{where}: empty flags")
    elif k in ("uname", "gname"):
        # mtree owner/group names; non-empty, no controls (value already non-empty).
        if any(ord(c) < 0x20 or ord(c) == 0x7F for c in v):
            die(f"{where}: invalid {k}")
    else:
        die(f"{where}: unknown known-attr handler {k}")


def load_critical(path: Path | None) -> set[str]:
    if path is None:
        return set()
    lines = path.read_bytes().decode("utf-8").splitlines()
    out = set()
    for line in lines:
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        out.add(line if line.startswith("./") else "./" + line)
    return out


def validate_mtree(path: Path, critical: set[str]) -> tuple[list[str], list[str]]:
    lines = read_mtree_lines(path)
    if not lines or lines[0] != "#mtree":
        die(f"{path}:1: first line must be '#mtree'")

    defaults: dict[str, str] = {}
    seen: dict[str, int] = {}
    errors: list[str] = []
    notes: list[str] = []
    entries = 0

    for lineno, raw in enumerate(lines[1:], 2):
        if raw.startswith("#"):
            die(f"{path}:{lineno}: comments other than '#mtree' are forbidden by S1 profile")
        if "\t" in raw:
            die(f"{path}:{lineno}: tab is forbidden")
        if "  " in raw or raw.endswith(" "):
            die(f"{path}:{lineno}: malformed spacing")
        toks = raw.split(" ")
        if not toks or any(t == "" for t in toks):
            die(f"{path}:{lineno}: malformed tokenization")
        if toks[0] == "/set":
            if len(toks) == 1:
                die(f"{path}:{lineno}: /set requires at least one attribute")
            for tok in toks[1:]:
                k, v = parse_attr(tok, where=f"{path}:{lineno}")
                if k not in KNOWN_ATTRS:
                    die(f"{path}:{lineno}: unknown attribute in /set: {k}")
                validate_known_attr(k, v, where=f"{path}:{lineno}")
                defaults[k] = v
            continue
        if toks[0] == "/unset":
            if len(toks) == 1:
                die(f"{path}:{lineno}: /unset without attribute is forbidden by S1 profile")
            for k in toks[1:]:
                if "=" in k:
                    die(f"{path}:{lineno}: malformed /unset token {k!r}")
                if k not in KNOWN_ATTRS:
                    die(f"{path}:{lineno}: unknown attribute in /unset: {k}")
                if k not in defaults:
                    die(f"{path}:{lineno}: /unset of absent default {k} (S1 profile)")
                del defaults[k]
            continue
        if toks[0].startswith("/"):
            die(f"{path}:{lineno}: unknown directive {toks[0]!r}")

        raw_path = toks[0]
        where = f"{path}:{lineno}"
        canon, had_trailing_slash = normalize_path(raw_path, where=where)
        if canon in seen:
            die(f"{where}: duplicate normalized path {canon!r} (first at line {seen[canon]})")
        seen[canon] = lineno

        attrs = dict(defaults)
        unknown: list[str] = []
        for tok in toks[1:]:
            k, v = parse_attr(tok, where=where)
            if k not in KNOWN_ATTRS:
                unknown.append(k)
                continue
            validate_known_attr(k, v, where=where)
            attrs[k] = v

        effective_type = attrs.get("type")
        if effective_type is None:
            errors.append(f"{where}: missing type for {canon}")
            continue
        if effective_type not in KNOWN_TYPES:
            errors.append(f"{where}: unsupported type {effective_type!r} for {canon}")
            continue

        if canon == "." and effective_type != "dir":
            errors.append(f"{where}: root entry '.' must be type=dir (got {effective_type!r})")
            continue
        if had_trailing_slash and effective_type != "dir":
            errors.append(f"{where}: trailing slash on non-dir entry: {canon} (type={effective_type})")
            continue
        if had_trailing_slash and effective_type == "dir":
            notes.append(f"note: {where}: trailing slash normalized on dir {canon}")

        is_critical = canon in critical
        if unknown:
            msg = f"{where}: unknown attribute(s) {unknown} on {canon}"
            if is_critical:
                errors.append(msg)
            else:
                notes.append("PARTIAL: " + msg)

        # type-specific checks
        if effective_type == "file":
            if "sha256digest" not in attrs:
                msg = f"{where}: file without sha256digest: {canon}"
                if is_critical:
                    errors.append(msg)
                else:
                    notes.append("PARTIAL: " + msg)
            if "size" not in attrs:
                msg = f"{where}: file without size: {canon}"
                if is_critical:
                    errors.append(msg)
                else:
                    notes.append("PARTIAL: " + msg)
        elif effective_type == "link":
            if "link" not in attrs:
                errors.append(f"{where}: link without link target: {canon}")
        elif effective_type == "dir":
            pass
        else:
            notes.append(f"PARTIAL: {where}: special type {effective_type} not fully verified for {canon}")

        # required metadata presence (mode/uid/gid/time) - report as partial when absent
        for req in ("mode", "uid", "gid", "time"):
            if req not in attrs:
                msg = f"{where}: missing {req} for {canon}"
                if is_critical:
                    errors.append(msg)
                else:
                    notes.append("PARTIAL: " + msg)

        if "md5digest" in attrs and "sha256digest" not in attrs:
            msg = f"{where}: md5digest present without sha256digest for {canon}"
            if is_critical:
                errors.append(msg)
            else:
                notes.append("PARTIAL: " + msg)

        entries += 1

    print(f"info: parsed entries={entries} defaults_end={len(defaults)} paths={len(seen)}")
    return errors, notes


def main(argv: list[str]) -> int:
    p = argparse.ArgumentParser(prog="verify-mtree.py")
    p.add_argument("mtree", type=Path, help="gzip-compressed ALPM mtree file")
    p.add_argument("--critical-list", type=Path, help="file listing critical paths (one per line)")
    args = p.parse_args(argv)

    critical = load_critical(args.critical_list)
    errors, notes = validate_mtree(args.mtree, critical)
    for n in notes:
        print(n)
    if errors:
        for e in errors:
            print(f"FAIL: {e}")
        print(f"FAIL: {len(errors)} error(s), {len(notes)} partial note(s)")
        return 1
    print(f"ok: verification passed ({len(notes)} partial note(s))")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main(sys.argv[1:]))
    except BrokenPipeError:
        print("error: broken pipe", file=sys.stderr)
        raise SystemExit(2)
