#!/usr/bin/env bash
set -euo pipefail

results=emulator-results
package=space.breixopd.atn
mkdir -p "$results"
trap 'adb logcat -d -s ATN_TEST:I ATN_TTS:I AndroidRuntime:E > "$results/logcat.txt" || true' EXIT

adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n "$package/.MainActivity"

python3 - "$results" <<'PY'
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

results = Path(sys.argv[1])

def capture(name):
    path = "/sdcard/atn-smoke.xml"
    subprocess.run(["adb", "shell", "uiautomator", "dump", path], check=True)
    xml = subprocess.check_output(["adb", "exec-out", "cat", path])
    (results / f"{name}.xml").write_bytes(xml)
    return list(ET.fromstring(xml).iter("node"))

def tap(nodes, label):
    node = next(n for n in nodes if n.get("text") == label)
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    subprocess.run(["adb", "shell", "input", "tap", str((left + right) // 2),
                    str((top + bottom) // 2)], check=True)

tap(capture("live"), "STUDIO")
studio = capture("studio")
assert any("Add an OpenAI API key" in n.get("text", "") for n in studio)
tap(studio, "Open Settings")
assert any(n.get("text") == "SCRIPT ENGINE" for n in capture("settings"))
print("Studio setup prompt opens Settings.")
PY

adb shell am force-stop "$package"
since=$(adb shell 'date "+%m-%d %H:%M:%S"' | tr -d '\r')
adb shell am start -n "$package/.DebugPipelineActivity" --ez voicePreview true --es engine device
path=$(python3 - "$since.000" <<'PY'
import subprocess
import sys

command = ["timeout", "420", "adb", "logcat", "-T", sys.argv[1], "-s",
           "ATN_TEST:I", "AndroidRuntime:E"]
with subprocess.Popen(command, stdout=subprocess.PIPE, text=True) as log:
    try:
        for line in log.stdout:
            if "PREVIEW DONE " in line:
                print(line.partition("PREVIEW DONE ")[2].strip())
                break
            if "PREVIEW FAILED" in line or "FATAL EXCEPTION" in line:
                raise SystemExit(line.strip())
        else:
            raise SystemExit("Android offline preview did not finish.")
    finally:
        log.terminate()
PY
)
adb exec-out run-as "$package" cat "$path" > "$results/voice-preview.wav"
python3 - "$results/voice-preview.wav" <<'PY'
from array import array
import sys
import wave

with wave.open(sys.argv[1]) as audio:
    assert (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) == (1, 2, 24_000)
    samples = array("h", audio.readframes(audio.getnframes()))
    assert len(samples) >= 24_000 * 20
    assert max(map(abs, samples)) > 1000
    print(f"Offline preview: {len(samples)/24_000:.2f} s, audible 24 kHz mono PCM.")
PY
