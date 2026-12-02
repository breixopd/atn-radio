"""API 35 fixture: import private synthetic WAV and verify the ATN media session."""
import math
import re
import struct
import subprocess
import tempfile
import time
import wave
import xml.etree.ElementTree as ET

PKG = "space.breixopd.atn"
TRACK = "atn-rotation-probe"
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

def setting(name):
    return adb("shell", "settings", "get", "system", name)

def set_rotation(name, value):
    if value == "null":
        adb("shell", "settings", "delete", "system", name)
    else:
        adb("shell", "settings", "put", "system", name, value)

def state(expected, title=TRACK):
    for _ in range(14):
        dump = adb("shell", "dumpsys", "media_session")
        for line in dump.splitlines():
            if title not in line:
                continue
            # Do not match another application's state or the previous track.
            i = dump.find(line)
            window = dump[max(0, i-1100):i+1100]
            if PKG not in window:
                continue
            pairs = re.findall(r"PlaybackState\s*\{state=(\d+),\s*position=(-?\d+)", window)
            if len(pairs) == 1 and int(pairs[0][0]) == expected:
                return int(pairs[0][1])
        time.sleep(0.6)
    raise AssertionError(f"Expected ATN imported-track MediaSession state={expected}")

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

def seek_import():
    tap(find(lambda n: n.get("text") == "LIBRARY", "ATN Library not reachable"))
    tap(scroll_library_to(lambda n: n.get("text") == "Import", "ATN Local Import action not visible"))
    try:
        node = find(lambda n: TRACK in n.get("text",""), "Fixture not in recent files", tries=2)
    except AssertionError:
        tap(find(lambda n: n.get("content-desc") == "Show roots", "DocumentsUI roots missing"))
        tap(find(lambda n: n.get("text") == "Downloads", "Downloads root missing"))
        node = find(lambda n: TRACK in n.get("text",""), "Fixture missing from Downloads")
    tap(node)
    tap(scroll_library_to(lambda n: n.get("content-desc","").startswith("Play "+TRACK),
        "Imported fixture did not appear in Library"))

original = {n: setting(n) for n in ("accelerometer_rotation", "user_rotation")}
with tempfile.TemporaryDirectory() as temp:
    filename = temp + "/" + TRACK + ".wav"
    rate = 8000
    second = b"".join(struct.pack("<h", int(700*math.sin(2*math.pi*440*i/rate))) for i in range(rate))
    with wave.open(filename, "wb") as audio:
        audio.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        audio.writeframes(second * 120)
    adb("push", filename, REMOTE)
try:
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + REMOTE)
    # Match the existing smoke preflight; a fresh emulator can show a permission dialog.
    adb("install", "-r", "-g", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    seek_import()
    state(3)
    time.sleep(2)
    adb("shell", "input", "keyevent", "KEYCODE_MEDIA_PAUSE")
    paused = state(2)
    assert paused >= 500, f"Imported audio never progressed: {paused}"
    width, height = display_dimensions()
    assert height > width, "Expected portrait before rotation"
    set_rotation("accelerometer_rotation", "0")
    set_rotation("user_rotation", "1")
    find(lambda n: n.get("text") == "LIBRARY", "ATN Library missing following rotation")
    width, height = display_dimensions()
    assert width > height, "Rotation did not reach landscape"
    assert state(2) == paused, "Rotation changed paused position"
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    state(2)
    adb("shell", "input", "keyevent", "KEYCODE_MEDIA_PLAY")
    resumed = state(3)
    assert resumed >= paused, f"System resume lost position: {resumed} < {paused}"
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    find(lambda n: n.get("text") == "LIBRARY", "ATN Library missing after foreground return")
    state(3)
    print(f"Imported audio retained {paused} ms across rotation and resumed through Android media session.")
finally:
    for name, value in original.items():
        set_rotation(name, value)
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "rm", "-f", REMOTE)
