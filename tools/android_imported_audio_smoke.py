"""API 35 product check: DocumentsUI, Library, and Live playback with a synthetic WAV."""
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import sys
import subprocess
import tempfile
import time
import wave
import xml.etree.ElementTree as ET

PKG = "space.breixopd.atn"
TRACK = "atn-finished-replay-probe"
MODE = sys.argv[1]
if MODE not in ("baseline", "candidate"):
    raise ValueError("Use baseline or candidate")
RESULTS = Path("emulator-results") / MODE
RESULTS.mkdir(parents=True, exist_ok=True)
DURATION_SECONDS = 15
REMOTE = "/sdcard/Download/" + TRACK + ".wav"

def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=22).strip()

def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/atn-rotation-ui.xml")
    return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/atn-rotation-ui.xml")).iter("node"))

def find(test, description, tries=6):
    for _ in range(tries):
        try:
            node = next((n for n in dump() if test(n)), None)
        except (subprocess.SubprocessError, ET.ParseError):
            node = None
        if node is not None:
            return node
        time.sleep(0.5)
    try:
        print("Visible UI labels:", [(n.get("package"), n.get("text"), n.get("content-desc")) for n in dump() if n.get("text") or n.get("content-desc")][:30], flush=True)
    except (subprocess.SubprocessError, ET.ParseError):
        print("Visible UI unavailable", flush=True)
    raise AssertionError(description)

def tap(node):
    l, t, r, b = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((l+r)//2), str((t+b)//2))

def display_dimensions():
    png = subprocess.check_output(["adb", "exec-out", "screencap", "-p"], timeout=15)
    assert png[12:16] == b"IHDR", "Expected Android screenshot"
    return struct.unpack(">II", png[16:24])

def scroll_library_to(test, description):
    width, height = display_dimensions()
    for _ in range(7):
        node = next((node for node in dump() if test(node)), None)
        if node is not None:
            return node
        adb("shell", "input", "swipe", str(width // 2), str(height * 7 // 10),
            str(width // 2), str(height * 3 // 10), "400")
        time.sleep(0.35)
    return find(test, description, tries=1)

def reveal_import():
    tap(find(lambda n: n.get("text") == "LIBRARY", "ATN Library not reachable"))
    tap(scroll_library_to(lambda n: n.get("text") == "Import", "ATN Local Import action not visible"))
    fixture = lambda n: "documentsui" in n.get("package", "") and TRACK in n.get("text", "")
    try:
        node = find(fixture, "Fixture not in recent files; opening Downloads", tries=2)
    except AssertionError:
        tap(find(lambda n: n.get("content-desc") == "Show roots", "DocumentsUI roots missing"))
        tap(find(lambda n: n.get("text") == "Downloads", "Downloads root missing"))
        node = find(fixture, "Fixture missing from Downloads")
    print("Selected through real DocumentsUI:", node.get("package"), node.get("text"), flush=True)
    tap(node)
    return scroll_library_to(
        lambda n: n.get("package") == PKG and n.get("content-desc") == "Play " + TRACK,
        "Imported fixture did not appear in Library",
    )

def save_screen(name):
    with (RESULTS / (name + ".png")).open("wb") as stream:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=stream, timeout=15, check=True)

def confirm_import(expected_hash):
    last_error = None
    for _ in range(5):
        try:
            rows = json.loads(adb("exec-out", "run-as", PKG, "cat", "files/library.json"))
            break
        except (json.JSONDecodeError, subprocess.SubprocessError) as exc:
            last_error = exc
            time.sleep(0.35)
    else:
        raise AssertionError(f"Library index did not persist: {last_error}")
    assert len(rows) == 1 and rows[0]["title"] == TRACK, f"Expected one exact Library item: {rows}"
    basename = rows[0]["fileName"]
    assert re.fullmatch(r"[a-f0-9-]{36}\.wav", basename), basename
    copied = subprocess.check_output(
        ["adb", "exec-out", "run-as", PKG, "cat", "files/imports/" + basename], timeout=15,
    )
    actual = hashlib.sha256(copied).hexdigest()
    assert actual == expected_hash, f"Imported bytes differ: {actual} != {expected_hash}"
    report = {"library_items": len(rows), "title": TRACK, "bytes": len(copied), "sha256": actual}
    (RESULTS / "import-proof.json").write_text(json.dumps(report, indent=2) + "\n")
    print("ATN Library persisted exactly one byte-identical WAV:", report, flush=True)

TIMER = re.compile(r"(\d+):(\d{2})\s*/\s*(\d+):(\d{2})")

def read_live():
    nodes = [n for n in dump() if n.get("package") == PKG]
    labels = [n.get("text", "") for n in nodes]
    durations = [m for label in labels if (m := TIMER.fullmatch(label))]
    pos, length = None, None
    if len(durations) == 1:
        m, s, lm, ls = map(int, durations[0].groups())
        pos, length = m * 60 + s, lm * 60 + ls
    return {
        "playing": "PLAYING NOW" in labels,
        "position_s": pos,
        "duration_s": length,
        "control": next((n.get("content-desc") for n in nodes if n.get("content-desc") in ("Play", "Pause")), None),
        "status": [x for x in labels if x.startswith(("Buffering audio", "Paused while", "Couldn", "LIVE FROM", "PLAYING NOW"))],
    }

def wait_live(phase, ready, seconds=38):
    deadline = time.monotonic() + seconds
    history = []
    while time.monotonic() < deadline:
        try:
            snap = read_live()
        except (subprocess.SubprocessError, ET.ParseError) as exc:
            history.append({"uia_error": str(exc)})
        else:
            history.append(snap)
            ok = ready(snap)
            if ok:
                return snap
            if any(x.startswith("Couldn") for x in snap["status"]):
                break
        time.sleep(0.35)
    raise AssertionError(f"{phase} never reached: {history[-8:]}")

def press_live(control):
    tap(find(lambda n: n.get("package") == PKG and n.get("content-desc") == control,
             f"Live {control} control not found"))

def sample(marker, snap):
    print(marker + ":", snap, flush=True)
    with (RESULTS / "live-observations.jsonl").open("a") as out:
        out.write(json.dumps({"phase": marker, **snap}) + "\n")

def playing(s):
    return s["playing"] and s["control"] == "Pause" and s["duration_s"] == DURATION_SECONDS and s["position_s"] is not None


def ended(s):
    return (not s["playing"] and s["control"] == "Play" and
            s["duration_s"] == DURATION_SECONDS and s["position_s"] == DURATION_SECONDS)

def wait_finished(phase):
    snap = wait_live(phase, ended, seconds=32)
    sample(phase, snap)
    return snap

def require_blocked_after_play():
    settled = 0

    def remains_finished(s):
        nonlocal settled
        if s["playing"] or (s["position_s"] is not None and s["position_s"] < DURATION_SECONDS):
            raise AssertionError(f"Baseline replayed instead of reproducing the bug: {s}")
        settled = settled + 1 if ended(s) else 0
        return settled == 3

    snap = wait_live("baseline: after tapping replay, still finished", remains_finished, seconds=22)
    sample("baseline_blocked_replay", snap)
    save_screen("live-replay-stuck")

def require_replay(label):
    snap = wait_live(label + ": playing near start",
                     lambda s: playing(s) and s["position_s"] <= 8, seconds=22)
    sample(label, snap)
    advanced = wait_live(label + ": elapsed time advanced from restart",
                         lambda s: playing(s) and s["position_s"] >= snap["position_s"] + 2, seconds=22)
    sample(label + "_advanced", advanced)

with tempfile.TemporaryDirectory() as temp:
    filename = Path(temp) / (TRACK + ".wav")
    rate = 8000
    second = b"".join(struct.pack("<h", int(700*math.sin(2*math.pi*440*i/rate))) for i in range(rate))
    with wave.open(str(filename), "wb") as audio:
        audio.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        audio.writeframes(second * DURATION_SECONDS)
    expected_hash = hashlib.sha256(filename.read_bytes()).hexdigest()
    adb("push", str(filename), REMOTE)
try:
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + REMOTE)
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    row = reveal_import()
    confirm_import(expected_hash)
    tap(row)
    tap(find(lambda n: n.get("package") == PKG and n.get("text") == "LIVE", "Live tab not reachable"))
    sample("initial_playing", wait_live("initial imported WAV playback", playing))
    wait_finished("initial_track_finished")

    press_live("Play")
    if MODE == "baseline":
        require_blocked_after_play()
        print("REPRODUCED: Live Play left the selected track stopped at its finished position.", flush=True)
    else:
        require_replay("live_replay")
        save_screen("live-replayed")
        wait_finished("live_replay_finished")
        tap(find(lambda n: n.get("package") == PKG and n.get("text") == "LIBRARY", "Library tab not reachable"))
        row = scroll_library_to(
            lambda n: n.get("package") == PKG and n.get("content-desc") == "Play " + TRACK,
            "Same Library item no longer visible",
        )
        tap(row)
        tap(find(lambda n: n.get("package") == PKG and n.get("text") == "LIVE", "Live tab not reachable"))
        require_replay("library_replay")
        print("VERIFIED: both Live Play and Library Play restarted the finished track.", flush=True)
except Exception:
    for label, fn in [
        ("screen", lambda: save_screen("failure")),
        ("ui", lambda: (RESULTS / "failure-ui.xml").write_text(
            adb("exec-out", "cat", "/sdcard/atn-rotation-ui.xml") + "\n")),
        ("media-logcat", lambda: (RESULTS / "media-logcat.txt").write_text(
            adb("logcat", "-d", "-t", "500", "-s", "ExoPlayerImplInternal", "MediaCodecAudioRenderer",
                "AudioTrack", "AndroidRuntime") + "\n")),
    ]:
        try:
            fn()
        except Exception as exc:
            print(f"Diagnostic {label} unavailable: {exc}", flush=True)
    raise
finally:
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "rm", "-f", REMOTE, "/sdcard/atn-rotation-ui.xml")
