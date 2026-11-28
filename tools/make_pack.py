#!/usr/bin/env python3
"""Build a public ATN show pack from a completed show directory.

A pack is a ZIP with this layout:

    shows/<show-id>/meta.json
    shows/<show-id>/script.json
    shows/<show-id>/show.wav

The app verifies the ZIP length and SHA-256 from packs/index.json before
installing anything, so publish the printed index entry after uploading.

Example:

    python3 tools/make_pack.py \
        --show /tmp/atn-show \
        --id pilot-2026-11 \
        --title "Pilot: Parades, Power, and the Damn Tides" \
        --description "A 3.5-minute sample rendered offline." \
        --url https://git.example/api/packages/owner/generic/atn-radio-packs/pilot-2026-11/pilot-2026-11.zip \
        --out /tmp/packs
"""

from __future__ import annotations

import argparse
import datetime
import hashlib
import json
import shutil
import tempfile
import zipfile
from pathlib import Path


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(256 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--show", required=True, type=Path, help="completed show directory")
    parser.add_argument("--id", required=True, help="stable pack id, e.g. pilot-2026-11")
    parser.add_argument("--title", required=True)
    parser.add_argument("--description", required=True)
    parser.add_argument("--url", required=True, help="public URL of the uploaded ZIP")
    parser.add_argument("--out", required=True, type=Path, help="directory for the ZIP")
    args = parser.parse_args()

    show = args.show.resolve()
    meta_file = show / "meta.json"
    if not meta_file.exists():
        raise SystemExit(f"missing {meta_file}")
    meta = json.loads(meta_file.read_text())
    show_id = meta.get("id", "").strip()
    if not show_id:
        raise SystemExit("meta.json has no id")
    for name in ("script.json", "show.wav"):
        if not (show / name).exists():
            raise SystemExit(f"missing {show / name}")

    args.out.mkdir(parents=True, exist_ok=True)
    target = args.out / f"{args.id}.zip"
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp) / "shows" / show_id
        root.mkdir(parents=True)
        for name in ("meta.json", "script.json", "show.wav"):
            shutil.copy2(show / name, root / name)
        with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
            for path in sorted((Path(temp) / "shows").rglob("*")):
                archive.write(path, path.relative_to(temp).as_posix())

    entry = {
        "id": args.id,
        "title": args.title,
        "description": args.description,
        "url": args.url,
        "sha256": sha256(target),
        "bytes": target.stat().st_size,
        "showCount": 1,
        "createdAt": datetime.date.today().isoformat(),
    }
    print(f"wrote {target} ({entry['bytes']} bytes)")
    print(json.dumps(entry, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
