#!/usr/bin/env python3
"""Build a short, original ATN demo using espeak-ng and ffmpeg.

This is a development placeholder for the real Azure/Kokoro voice pipeline.
It proves the Android playback path end to end without shipping anyone else's
audio. Run from the repository root:

    python3 tools/make_demo.py
"""

from __future__ import annotations

import json
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app" / "src" / "main" / "assets" / "demo" / "atn_demo.mp3"


def run(args: list[str]) -> None:
    subprocess.run(args, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def duration_ms(path: Path) -> int:
    probe = subprocess.run(
        [
            "ffprobe",
            "-v",
            "error",
            "-show_entries",
            "format=duration",
            "-of",
            "json",
            str(path),
        ],
        check=True,
        capture_output=True,
        text=True,
    )
    seconds = float(json.loads(probe.stdout)["format"]["duration"])
    return round(seconds * 1000)


def synth_line(tmp: Path, index: int, voice: str, speed: int, pitch: int, text: str) -> Path:
    path = tmp / f"line_{index:02d}.wav"
    run(
        [
            "espeak-ng",
            "-v",
            voice,
            "-s",
            str(speed),
            "-p",
            str(pitch),
            "-a",
            "180",
            "-w",
            str(path),
            text,
        ]
    )
    converted = tmp / f"line_{index:02d}_44k.wav"
    run(
        [
            "ffmpeg",
            "-y",
            "-i",
            str(path),
            "-ar",
            "44100",
            "-ac",
            "2",
            str(converted),
        ]
    )
    return converted


# (voice, speed, pitch, pause after, text)
LINES = [
    (
        "en-us+m3",
        150,
        38,
        900,
        "You are listening to A T N, The American Truth Network. "
        "All the truth that's fit to shout.",
    ),
    (
        "en-us+m3",
        178,
        30,
        500,
        "The city spent four million dollars to find out traffic is bad. "
        "Four million! I could have told them that for a sandwich and a shit attitude.",
    ),
    (
        "en-us+f3",
        168,
        62,
        500,
        "Buck, my homeowners association says I can't fly my flag. "
        "It's a gas station flag. It says open.",
    ),
    (
        "en-us+m2",
        150,
        44,
        400,
        "The traffic study also recommended forty new buses.",
    ),
    ("en-us+m3", 184, 28, 350, "Woke buses."),
    ("en-us+m2", 146, 42, 800, "The buses are gray."),
    (
        "en-us+f4",
        188,
        68,
        800,
        "Liberty Jerky. It's meat with a mission. "
        "Now in Freedom Flamin' and Quiet Compliance.",
    ),
    (
        "en-us+f2",
        170,
        58,
        800,
        "Weather for your location. Currently eighty two and aggressively sunny. "
        "The forecast says, outside.",
    ),
    (
        "en-us+m4",
        180,
        32,
        900,
        "The scoreboard nobody asked for. The home team lost. "
        "The away team also lost. And the refs were paid in chili.",
    ),
    (
        "en-us+m3",
        148,
        36,
        0,
        "A T N. We regret the error, but not the ratings.",
    ),
]


def main() -> None:
    for binary in ("espeak-ng", "ffmpeg", "ffprobe"):
        if shutil.which(binary) is None:
            raise SystemExit(f"missing {binary}")

    OUT.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="atn-demo-") as tmp_name:
        tmp = Path(tmp_name)
        timeline: list[tuple[Path, int]] = []
        cursor = 300
        for index, (voice, speed, pitch, pause, text) in enumerate(LINES):
            line = synth_line(tmp, index, voice, speed, pitch, text)
            timeline.append((line, cursor))
            cursor += duration_ms(line) + pause

        total_ms = cursor + 1200
        bed = tmp / "bed.wav"
        run(
            [
                "ffmpeg",
                "-y",
                "-f",
                "lavfi",
                "-i",
                f"sine=frequency=55:duration={total_ms / 1000:.3f}",
                "-f",
                "lavfi",
                "-i",
                f"sine=frequency=110:duration={total_ms / 1000:.3f}",
                "-f",
                "lavfi",
                "-i",
                f"sine=frequency=220:duration={total_ms / 1000:.3f}",
                "-f",
                "lavfi",
                "-i",
                f"anoisesrc=color=pink:amplitude=0.015:duration={total_ms / 1000:.3f}",
                "-filter_complex",
                "[0:a]volume=0.10,tremolo=f=1.8:d=0.6[a];"
                "[1:a]volume=0.035[b];"
                "[2:a]volume=0.018[c];"
                "[3:a]highpass=f=5000,volume=0.10[d];"
                "[a][b][c][d]amix=inputs=4:duration=longest:normalize=0,"
                "lowpass=f=7000,alimiter=limit=0.7[out]",
                "-map",
                "[out]",
                "-ar",
                "44100",
                "-ac",
                "2",
                str(bed),
            ]
        )

        inputs = ["-i", str(bed)]
        filters = []
        labels = ["[0:a]"]
        for index, (line, start_ms) in enumerate(timeline, start=1):
            inputs.extend(["-i", str(line)])
            filters.append(f"[{index}:a]adelay={start_ms}|{start_ms},volume=1.0[v{index}]")
            labels.append(f"[v{index}]")

        filters.append(
            "".join(labels)
            + f"amix=inputs={len(labels)}:duration=longest:normalize=0,"
            + "acompressor=threshold=0.12:ratio=3:attack=8:release=120,"
            + "loudnorm=I=-16:TP=-1.5:LRA=9,"
            + "alimiter=limit=0.95[out]"
        )

        run(
            [
                "ffmpeg",
                "-y",
                *inputs,
                "-filter_complex",
                ";".join(filters),
                "-map",
                "[out]",
                "-t",
                f"{total_ms / 1000:.3f}",
                "-ar",
                "44100",
                "-ac",
                "2",
                "-codec:a",
                "libmp3lame",
                "-b:a",
                "112k",
                str(OUT),
            ]
        )

    print(f"wrote {OUT} ({OUT.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
