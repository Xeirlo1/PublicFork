#!/usr/bin/env python3
"""Remove the upstream ARM64-only X11 AWT shim from the ARM32 Android JRE archive.

Android uses libawt_headless.so, not the desktop X11 backend libawt_xawt.so.
The current upstream ARM32 Java 25 archive contains an AArch64 copy of that
unused desktop-only library. Every other ELF is checked and must be ARM32.
"""
import io
import os
import struct
import sys
import tarfile
import tempfile

if len(sys.argv) != 3 or sys.argv[2] != "armeabi-v7a":
    raise SystemExit("usage: prepare_android_runtime.py <runtime.tar.xz> armeabi-v7a")

path = sys.argv[1]
kept = []
removed = []
with tarfile.open(path, "r:xz") as source:
    for member in source.getmembers():
        if not member.isfile():
            kept.append((member, None))
            continue
        stream = source.extractfile(member)
        data = stream.read() if stream else b""
        base = os.path.basename(member.name)
        if base.endswith(".so") and len(data) >= 20 and data[:4] == b"\x7fELF":
            machine = struct.unpack_from("<H", data, 18)[0]
            if machine == 183 and base == "libawt_xawt.so":
                removed.append(member.name)
                continue
            if machine != 40:
                raise SystemExit(f"unexpected non-ARM32 ELF in {path}: {member.name} (e_machine={machine})")
        kept.append((member, data))

if removed:
    fd, temp_path = tempfile.mkstemp(prefix="jre-arm32-", suffix=".tar.xz", dir=os.path.dirname(path))
    os.close(fd)
    try:
        with tarfile.open(temp_path, "w:xz") as target:
            for member, data in kept:
                target.addfile(member, None if data is None else io.BytesIO(data))
        os.replace(temp_path, path)
    finally:
        if os.path.exists(temp_path):
            os.unlink(temp_path)
    print("Removed unused desktop X11 backend(s) from Android ARM32 runtime:", ", ".join(removed))
else:
    print("No incompatible desktop X11 backend found; runtime archive unchanged.")
