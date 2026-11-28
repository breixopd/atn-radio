"""Download pinned voice assets, then render a reproducible CPU listening test."""

import argparse
import json
import platform
from pathlib import Path
import resource
from statistics import median
import time


MODELS = {
    "supertonic": (
        ("Supertone/supertonic-3", "3cadd1ee6394adea1bd021217a0e650ede09a323",
         "supertonic", ["onnx/*", "voice_styles/*"]),
    ),
    "neutts": (
        ("neuphonic/neutts-2e-q4-gguf", "a0edd54d9efbb49dcf55011fbbee740288c25a00",
         "backbone", ["neutts-2e-Q4_0.gguf"]),
        ("neuphonic/neucodec-onnx-decoder-int8", "d4b449d34211ffe3b5efc57fa464b37393f8ce7f",
         "onnx-codec", ["model.onnx"]),
    ),
}

BUCK = "The meeting is at four. They moved it again. I cleared my whole damn afternoon for this."
CALLER = "Buck, they put me on hold long enough for the pothole to qualify for historic preservation."


def prepare(engine: str, models: Path) -> None:
    from huggingface_hub import snapshot_download

    for repo, revision, directory, patterns in MODELS[engine]:
        snapshot_download(repo, revision=revision, local_dir=models / directory, allow_patterns=patterns)


def render(engine: str, models: Path, output: Path) -> None:
    import numpy as np
    import soundfile as sf

    output.mkdir(parents=True, exist_ok=True)
    started = time.perf_counter()
    if engine == "supertonic":
        from supertonic import TTS

        tts = TTS(model_dir=models / "supertonic", auto_download=False,
                  intra_op_num_threads=4, inter_op_num_threads=1)
        sample_rate = tts.sample_rate
        host = tts.get_voice_style("M1")
        guest = tts.get_voice_style("F1")
        tagged = "The meeting is at four. <sigh> They moved it again. I cleared my whole damn afternoon for this."
        takes = [
            ("synthetic-disclosure", "This is an AI-generated voice audition.", host, 8),
            ("buck-plain", BUCK, host, 8),
            ("buck-sigh-8-steps", tagged, host, 8),
            ("buck-sigh-4-steps", tagged, host, 4),
            ("caller-plain", CALLER, guest, 8),
            ("caller-laugh", "<laugh> " + CALLER, guest, 8),
        ]

        def synthesize(text, voice, steps):
            audio, _ = tts.synthesize(text, voice, total_steps=steps, speed=1.0, lang="en")
            return audio
    else:
        from neutts import NeuTTS2E
        import torch

        torch.set_num_threads(4)
        sample_rate = 24_000
        tts = NeuTTS2E(backbone_repo=str(models / "backbone" / "neutts-2e-Q4_0.gguf"),
                       codec_repo=str(models / "onnx-codec" / "model.onnx"), seed=42)
        takes = [
            ("buck-neutral", BUCK, "steven", "neutral"),
            ("buck-angry", BUCK, "steven", "angry"),
            ("buck-surprised", BUCK, "steven", "surprised"),
            ("caller-neutral", CALLER, "emily", "neutral"),
        ]

        def synthesize(text, voice, emotion):
            return tts.infer(text, speaker=voice, emotion=emotion, temperature=0.8, top_k=50)

    load_seconds = time.perf_counter() - started
    timings = []
    for name, text, voice, control in takes:
        render_seconds = []
        factors = []
        for run in range(3 if engine == "supertonic" else 1):
            # Give the step-count comparison identical starting noise.
            np.random.seed(42)
            started = time.perf_counter()
            audio = np.asarray(synthesize(text, voice, control)).reshape(-1)
            elapsed = time.perf_counter() - started
            duration = len(audio) / sample_rate
            if duration < 0.25 or not np.isfinite(audio).all() or np.max(np.abs(audio)) < 1e-4:
                raise RuntimeError(f"{name}: invalid or silent audio")
            if run == 0:
                sf.write(output / f"{name}.wav", audio, sample_rate, subtype="PCM_16")
            render_seconds.append(round(elapsed, 3))
            factors.append(elapsed / duration)
        timings.append({
            "clip": name, "audio_seconds": round(duration, 3), "render_seconds": render_seconds,
            "median_rtf": round(median(factors), 3),
        })

    report = {
        "engine": engine, "platform": platform.platform(), "model_load_seconds": round(load_seconds, 3),
        "peak_rss_kib": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
        "sample_rate_hz": sample_rate,
        "models": {repo: revision for repo, revision, _, _ in MODELS[engine]},
        "clips": timings,
    }
    (output / "metrics.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["prepare", "render"])
    parser.add_argument("engine", choices=MODELS)
    parser.add_argument("models", type=Path)
    parser.add_argument("output", type=Path, nargs="?")
    args = parser.parse_args()
    if args.command == "prepare":
        prepare(args.engine, args.models.resolve())
    elif args.output is None:
        parser.error("render requires an output directory")
    else:
        render(args.engine, args.models.resolve(), args.output)


if __name__ == "__main__":
    main()
