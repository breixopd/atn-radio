# Testing ATN Radio

## Unit tests

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:testDebugUnitTest
```

The JVM tests cover WAV round-tripping, speech chunking, prompt construction, Responses API script parsing, hard news filtering, script length enforcement, and pack checksums, archive paths and show ownership. They do not load Kokoro; that needs Android.

Static analysis:

```bash
./gradlew :app:lintDebug
```

Before uploading a signed arm64 APK, run the release check (Python 3.11+):

```bash
python3 tools/check_release.py app/build/outputs/apk/release/app-release.apk
```

It verifies APK signing, ABI and 16 KiB native library alignment, the upload size limit, and that the model and debug harness are excluded.

## Measured on the emulator

These are software-GPU emulator numbers, not phone numbers:

| Check | Result |
| --- | --- |
| 4-minute show, 9 segments | 210.7 s audio, 411.1 s wall clock, 2.0× realtime, 10.1 MB WAV |
| Kokoro model load | 7.4 s, 38 voices, CPU arena disabled |
| Script-only, 4 min | 10.2 s, 542 words, ~3.8 min |
| Script-only, 8 min | 20.7 s, 1,115 words, ~7.8 min |
| Script-only, 12 min | 56.2 s, 1,726 words, ~12.1 min |
| Script-only, 16 min | 61.7 s, 2,290 words, ~16.0 min |
| Script-only, 20 min (two acts) | 57.4 s, 2,809 words, ~19.6 min |
| Model download | 7.4 s for 92,361,116 bytes, SHA-256 verified |
| Release APK | 85,759,551 bytes, signed, arm64-v8a, no bundled model |
| Pilot pack install | 7.5 MB ZIP, SHA-256 verified, show copied and playable |
| Weekend pack upload/download | 8.0 MB ZIP, anonymous download hash matched |
| `:app:lintDebug` | 0 errors, 67 warnings (mostly newer-dependency notices) |

The 20-minute slot is produced as two 10-minute acts with disjoint headline sets and merged with a station transition. Shorter slots use one completion plus up to two expansion passes.

The 0.1.1 arm64 release is 85,583,159 bytes and passes 16 KiB alignment checks.
Its corresponding debug build rendered the matched 32.98-second Kokoro preview on
the x86_64 emulator after the ONNX Runtime upgrade. The
[hosted Android build](https://github.com/breixopd/atn-radio/actions/runs/46182373132)
also passed unit tests and lint. These checks do not replace a physical arm64 install
or Bluetooth/AUX test.

The subsequent single-session Kokoro change produced the same 791,400 PCM samples
as 0.1.1 in the matched emulator preview. One observed cold load was 8.59 s vs.
9.18 s for 0.1.1, which is insufficient to claim a consistent wall-clock speedup.
A fresh download also installed all 92,361,116 bytes after the streaming hash check.
Reusing audio buffers and normalizing in place kept the matched WAV byte-for-byte
identical. On the 540 × 960 emulator, Studio showed **Generate show** before the
Control Room without scrolling. The test device already had an OpenAI key; the
missing-setup and cancellation paths still need an interactive check.

## Emulator smoke test

The debug build includes `DebugPipelineActivity`, which seeds an OpenAI key, runs the full pipeline and logs progress and timings under the `ATN_TEST` tag. It is not present in release builds.

```bash
export ANDROID_HOME=/path/to/android-sdk
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"

# Build and install
./gradlew :app:assembleDebug
adb install -r -g app/build/outputs/apk/debug/app-debug.apk

# Optional: small headless AVD
avdmanager create avd -n atn35 -k 'system-images;android-35;google_apis;x86_64' -d pixel_6
export ANDROID_AVD_HOME=/path/to/avd
emulator -avd atn35 -no-window -no-audio -no-boot-anim \
  -gpu swiftshader_indirect -cores 4 -no-snapshot &

# Save an OpenAI key in the debug app's Settings, then run a 4-minute show.
adb logcat -c
adb shell 'am start -n space.breixopd.atn/.DebugPipelineActivity \
  --ei minutes 4 --es engine device --es city "Washington, DC" --ez explicit true'
adb logcat -s ATN_TEST:I AndroidRuntime:E
```

To test only the script path, add `--ez scriptOnly true` inside the quoted command.

### Matched voice preview

This renders the same fictional script through either engine, with the same speakers and
timing, without calling OpenAI or the live-data feeds. For Azure, save the key and region
in Settings first.

```bash
adb shell am start -n space.breixopd.atn/.DebugPipelineActivity \
  --ez voicePreview true --es engine device
# Use --es engine azure with the same command for the comparison.
adb logcat -s ATN_TEST:I
```

Use the `PREVIEW DONE` path to pull the WAV as below. For a blind comparison, match output
loudness, label the clips A and B, and compare comic timing, character distinction and
pronunciation before revealing the engine names.

A successful run ends with a `DONE` line containing the elapsed time, audio duration, realtime factor and the WAV path. Pull the file to inspect it:

```bash
adb shell run-as space.breixopd.atn ls -l files/shows
adb exec-out run-as space.breixopd.atn cat files/shows/<id>/show.wav > /tmp/atn-show.wav
file /tmp/atn-show.wav
```

For Azure, save the Speech key and region in the debug app's Settings, then use `--es engine azure` instead of `--es engine device`. Start with a 4-minute show; Azure F0 has a monthly character limit.

### Voice model download

Debug builds bundle the Kokoro weights. Release builds download them from Gitea, so test that path explicitly:

```bash
adb shell am start -n space.breixopd.atn/.DebugPipelineActivity --ez modelDownload true
adb logcat -s ATN_TEST:I AndroidRuntime:E
```

A successful run logs `MODEL DONE` with `92361116 bytes installed=true`. The harness deletes the local copy first, downloads it anonymously, verifies the pinned SHA-256 and only then moves it into `filesDir/kokoro/`.

## UI and playback

1. Open **Studio** without setup and check that the primary button opens Settings.
   Verify the message identifies the missing key, model, or Azure configuration.
2. Generate a show; the progress card should advance through live data, script, casting and mastering.
   On a separate run, tap **Stop generation** and verify that Studio returns to its
   idle state without publishing partial audio. A request already in flight may
   finish before it stops.
3. Play the finished show. Lock the screen and confirm playback continues.
4. Connect a Bluetooth speaker or car head unit and test play/pause and steering-wheel controls.
5. Import a small local audio file in **Library** and play it.
6. Open **Library → Packs**, install the pilot, confirm the show appears in Studio and plays with the correct title and "ATN Radio" artist. Remove the pack and confirm only its show disappears.
7. Toggle **Daily episode** in Settings and confirm the WorkManager job is scheduled:

```bash
adb shell dumpsys jobscheduler | grep -A 4 space.breixopd.atn
```

## Notes

- The first on-device run loads the 92 MB Kokoro model and is much slower than later runs. The debug APK carries the weights; the release APK downloads them once in Settings.
- The emulator uses a software GPU and is not a reliable measure of phone synthesis speed. Record the realtime factor from `ATN_TEST` on the target phone.
- Use the app's Settings rather than passing real API keys in shell arguments or ADB intents.
