#!/usr/bin/env python3
"""Check that an ATN release APK is signed, arm64-only, and 16 KiB aligned."""

import argparse
import hashlib
import os
from pathlib import Path
import struct
import subprocess
import zipfile


def check_elf(library: str, header: bytes) -> None:
    if header[:6] != b"\x7fELF\x02\x01":
        raise SystemExit(f"{library}: expected 64-bit little-endian ELF")
    offset = struct.unpack_from("<Q", header, 32)[0]
    size, count = struct.unpack_from("<HH", header, 54)
    loads = 0
    for i in range(count):
        entry = offset + i * size
        kind, _, file_offset, address, _, _, _, alignment = struct.unpack_from(
            "<IIQQQQQQ", header, entry
        )
        if kind == 1:
            loads += 1
            if alignment < 16384 or (address - file_offset) % 16384:
                raise SystemExit(f"{library}: load segment is not 16 KiB aligned")
    if not loads:
        raise SystemExit(f"{library}: no loadable segments")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--sdk", type=Path, default=os.environ.get("ANDROID_HOME"))
    args = parser.parse_args()
    if args.sdk is None:
        parser.error("set ANDROID_HOME or pass --sdk")
    tools = args.sdk / "build-tools" / "35.0.0"
    subprocess.run([tools / "apksigner", "verify", args.apk], check=True)
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", args.apk], check=True)
    manifest = subprocess.check_output(
        [tools / "aapt", "dump", "xmltree", args.apk, "AndroidManifest.xml"], text=True
    )
    if "DebugPipelineActivity" in manifest or "android:debuggable" in manifest:
        raise SystemExit("APK contains debug manifest entries")
    if args.apk.stat().st_size >= 100_000_000:
        raise SystemExit("APK exceeds the hosting size limit")
    with zipfile.ZipFile(args.apk) as archive:
        names = archive.namelist()
        if "assets/kokoro/model_quantized.onnx" in names:
            raise SystemExit("APK contains the downloadable Kokoro model")
        libraries = [name for name in names if name.startswith("lib/") and name.endswith(".so")]
        if not libraries or any(not name.startswith("lib/arm64-v8a/") for name in libraries):
            raise SystemExit("APK must contain only arm64 native libraries")
        for library in libraries:
            check_elf(library, archive.read(library))
    with args.apk.open("rb") as apk:
        digest = hashlib.file_digest(apk, "sha256").hexdigest()
    print(f"Verified {args.apk.name}: {args.apk.stat().st_size} bytes, SHA-256 {digest}")


if __name__ == "__main__":
    main()
