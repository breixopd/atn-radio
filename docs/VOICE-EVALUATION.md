# Offline voice evaluation

Keep Jokobee Kokoro as the baseline while auditioning engines on the same script. ATN
renders a complete show before playback, so sustained render speed, memory, and
distinct characters matter more than time to first audio.

| Candidate | What to test for ATN | Distribution |
| --- | --- | --- |
| [Phonon 31M](https://huggingface.co/gradium/phonon-31m-en) | First choice for the English cast. Gradium's native [Android CPU wrapper](https://github.com/gradium-ai/xn-ptts/blob/v0.7.1/android/README.md) supports the full 37-voice catalog and uses 64.5 MB Q8 weights plus voices. The optimized build requires Arm dot-product and FP16 instructions; check the generic path on older phones. The [MediaPipe pack](https://developers.google.com/edge/mediapipe/solutions/audio/text_to_speech) is simpler to wire up but only has five voices. | Apache-2.0 English weights and published catalog. The separate multilingual 40M weights are non-commercial. |
| [Kitten TTS 2 Nano INT8](https://huggingface.co/KittenML/kitten-tts-2-nano) | Size and speed candidate: the pinned English export (`0843ae6`) has a 17.4 MB INT8 graph, 5.2 MB voice archive, and about 3 MB of English G2P weights, excluding the runtime. Audition Otis, Vincent and Max for Buck, plus Martha for a radio guest. The [reference tests](https://github.com/KittenML/KittenTTS-react-native/blob/main/docs/guides/kitten-tts-2-tiny.md) report median render-time/audio-time ratios of 0.077 on Galaxy S25 and 0.154 on Pixel 6. Verify with ATN's script and Kotlin frontend. | Apache-2.0 weights and voices. The multilingual reference frontend relies on GPL eSpeak NG for most languages; evaluate the frontend separately. |
| [Pocket TTS](https://huggingface.co/litert-community/pocket-tts) | Multilingual candidate. Start with the 162.8 MB English MediaPipe bundle and its eight voices; add other language packs only on demand. No comparable Android benchmark for this exact bundle was found. | MIT runtime and CC BY 4.0 weights; preserve attribution and verify rights for the exact voices and any reference recordings. |
| [sherpa-onnx Kokoro v1.0 INT8](https://k2-fsa.github.io/sherpa/onnx/tts/all/Chinese-English/kokoro-multi-lang-v1_0.html) | Runtime alternative if Kokoro wins the listening test. Check all seven cast voices against the selected export; the similarly named v1.1 English catalog is much smaller. Compare phonemization and memory before migrating. | Check licenses for the exact frontend and assets. If testing alongside Jokobee, use sherpa's static Android AAR to avoid competing `libonnxruntime.so` copies. |

Supertonic 3 is an optional expression audition: it supports laughs and sighs but has
model-specific use and disclosure terms to review before distributing any pack. Android
system TTS is a fallback candidate for low-memory phones; exact offline voices depend
on the installed engine. Foreground-only GenAI TTS is a poor match for scheduled shows.
The expressively conditioned [NeuTTS-2E](https://huggingface.co/collections/neuphonic/neutts-2e)
is a desktop reference for angry and neutral reads. Its Q4 GGUF alone is about 301 MB,
before codec and runtime, so prioritize the smaller engines for the first phone port.

## Comparison

1. Cast voices separately, then freeze the mappings. Render the matched test in
   [TESTING.md](TESTING.md), plus saved 4- and 20-minute scripts with all seven roles,
   place names, scores, numbers, interruptions, and ordinary profanity.
2. Match loudness and shuffle labels. Score Buck's delivery, cast distinction,
   intelligibility, and timing. Mark omitted words, repetitions, and censorship.
   Keep station music and caller effects outside model comparisons.
3. On the target arm64 phone and a lower-tier phone, measure cold and warm runs in
   airplane mode, including a screen-off scheduled run. Record model/runtime hashes,
   load time, render seconds divided by audio seconds, peak PSS, and failures.
4. Promote an engine only after it wins the listening comparison and completes a
   full show on the target phone without destabilizing playback. Recheck native
   16 KiB alignment and redistribution terms on the exact shipping artifacts.

The current ATN baseline is about 411 s wall time for 211 s of audio on the emulator,
including script generation. Vendor numbers above are scouting data, not ATN results.

The first desktop audition used Gradium's `ptts` v0.7.1 CPU runner, English Q8 weights,
two threads, and catalog voices Trevor, Miles, Hadley, Easton, and Delia. Once the
model was loaded, five short lines rendered at a real-time factor of 0.126–0.157
(roughly 6–8× faster than playback), at up to 278 MB reported process RSS. This is
short-clip x86 Linux evidence, not Android speed or memory.

For Buck, audition a resonant, plainspoken American AM-radio host, with room to
slow down before punchlines and lean into a rant. Compare Miles, Russell, and Preston
on identical dialogue. Cast callers and studio guests separately and keep the
talk-radio persona in the writing and direction, not a real host's impersonation.

## Performance direction

Give a script turn a separate delivery field, e.g. `{"text":"They moved it again.",
"delivery":"heated"}`. Keep it optional for archived scripts. Split a turn only where
the performance changes. Then translate the cue per engine and ignore unsupported
cues rather than reading them aloud. Pauses and studio effects can be mixed locally.

The script schema now supports `neutral`, `heated`, `deadpan`, `hushed`, and
`excited`. Kokoro interprets these as pacing changes only. Where the selected
Azure voice supports them, ATN uses documented `angry`, `whispering`, and
`excited` styles without switching voices. This is separate from Supertonic's
native vocalizations such as sighs and laughs. Old scripts play with neutral
delivery.

| Engine | What it can do | Cost or constraint |
| --- | --- | --- |
| [NeuTTS-2E](https://huggingface.co/neuphonic/neutts-2e) | Offline `emotion="angry"` (or one of six other modes) per call, with the same speaker. Best first test for a Buck rant in a local model. | English-only early alpha, four fixed speakers; Q4 is about 301 MB before the codec and runtime. Phone throughput unverified. |
| [Chatterbox Turbo](https://huggingface.co/ResembleAI/chatterbox-turbo) | Inline cues including `[laugh]` and `[sigh]`. Useful for call-in realism; the documented nonverbal tags do not establish reliable angry delivery. | 350M parameters; consider for desktop-produced packs before a phone port. |
| [Inworld Realtime TTS-2](https://docs.inworld.ai/tts/capabilities/steering) | Inline natural-language direction and `[reset]` to return to normal delivery. TTS-2 Flash handles nonverbals such as `[laugh]` but ignores direction tags. | [On-Demand pricing](https://inworld.ai/pricing) lists $25 per million input characters for TTS-2 ($15 for Flash) and up to 70 minutes included. Verify the allowance and access on the account before relying on it. |
| [Gemini 3.8 Flash-Lite TTS](https://ai.google.dev/gemini-api/docs/speech-generation) | `style: "angry tone"` for a turn, inline vocalizations such as `<sigh>`, and multi-speaker generation. | [Free API tier where available](https://ai.google.dev/gemini-api/docs/pricing). Paid audio runs $0.0015/10 s through 2026, then $0.003/10 s; input extra. |

At 12 minutes daily, assuming about six characters per word and 143 words/minute,
Inworld TTS-2 would cost about $7.72 for 30 episodes before any free allowance or
retries. Gemini Flash-Lite paid audio alone would cost about $3.24 now or $6.48
at the January rate. For a $2/month target, use cloud synthesis only for selected
expressive turns and reuse saved audio. Try matched takes first to check that
emotion changes audibly, the speaker still sounds like the same person, profanity
survives, and the cue itself is never read.

### CI audition and phone target

Run **Offline voice audition** from GitHub Actions or run the `prepare` and
`render` commands in `tools/voice_audition.py`. The output is WAVs and a JSON
report of load time, seconds of audio, render time, real-time factor and peak
process RSS. Supertonic tests a plain read, `<sigh>` at four and eight denoising
steps with the same seed, and a different caller voice with `<laugh>`.
NeuTTS tests neutral, angry and surprised with the same host and words, and
one caller with a different voice. Its pinned GGUF plus INT8 ONNX decoder
total about 613 MB; the decoder is not size-free.

The Snapdragon 8 Gen 3 can reasonably audition both candidates. Use the Linux
Arm64 runner to screen CPU changes, then measure the actual Android app. Start
on CPU with two to four inference threads; on the phone, compare a full
20-minute script while playing cached audio, then check sustained speed, PSS
and temperature. Only increase threads or try an accelerator if a measured
bottleneck justifies it. Four versus eight Supertonic steps is a useful
speed/quality tradeoff to listen for before changing the app's default.

One local x64 run, restricted to four logical CPUs and three repeats per
Supertonic take, measured median RTF **0.394** for the eight-step sigh and
**0.174** for the four-step sigh. Peak process RSS was about **520 MiB**. These
are short-clip desktop measurements, without a listening verdict or thermal
measurement, and do not predict the phone's sustained performance.

The [Linux Arm64 CI run](https://github.com/breixopd/atn-radio/actions/runs/46180611844)
also rendered all six clips. The same sigh took a median **2.631 s** at eight
steps and **1.444 s** at four steps for **6.757 s** of audio. Peak process RSS
was about **521 MiB**. [Listen to its output](https://git.breixopd.space/api/packages/brei-bcb22a9e/generic/atn-radio-previews/2026-11-28/atn-supertonic-arm64-audition.mp3).

The x64 [sherpa-onnx 2.0.3 Supertonic INT8 export](https://k2-fsa.github.io/sherpa/onnx/tts/supertonic.html)
also rendered the paired sigh at median RTF **0.320** (eight steps) and **0.152**
(four steps), with about **347 MiB** peak RSS in a separate desktop process.
The Android prototype should use this export and the static sherpa AAR, test
its treatment of tags by ear, and resample its 44.1 kHz output to ATN's 24 kHz
before assembling a show. The current signed APK still uses Kokoro.

A separate Android 15 x86_64 emulator smoke test ran the upstream sherpa-onnx
2.0.3 Android CLI with the same INT8 export. A two-thread, four-step `<sigh>`
take produced a valid 44.1 kHz mono WAV, 3.746 s of audio in 1.185 s of measured
synthesis. This verifies that the Android native runtime and model can render
together. It does not establish cue quality, arm64 phone throughput, or ATN
integration.

The [in-app GitHub emulator audition](https://github.com/breixopd/atn-radio/actions/runs/46215530678)
then rendered 26.88 s of Supertonic audio through ATN's 24 kHz WAV renderer.
[Listen to the Android render](https://git.breixopd.space/api/packages/brei-bcb22a9e/generic/atn-radio-previews/2026-11-29/atn-supertonic-android.mp3).
The standard APK continues to offer Kokoro and the optional Azure API.

Keep the first in-app Supertonic build separate from the standard sideload APK
until the cast and phone performance are verified. The upstream static AAR's
arm64 library alone is 24.9 MB uncompressed; adding it to the 85.6 MB 0.1.1 APK
with the current native packaging would exceed Gitea's 100 MB upload limit.
It deflates to about 9.3 MB, but choosing compressed native libraries would
shift extraction and storage costs to installation. Measure the built artifact
and cold start before choosing a shipping configuration.

In a separate local x64 run with three pilot passages and a short cue take
(112.6 s of output per configuration), INT8 with two threads and four steps
finished in **20.8 s**; four threads and four steps took **23.1 s**. Eight
steps took **40.7 s** on two threads and **38.3 s** on four. Each configuration
ran each passage once, interleaved. Start the phone audition at two threads and
four steps, and compare the same script before raising either setting.
