# ATN Radio — Architecture

## Product shape

A personal talk station, not a streaming service.

- **Live**: a fresh rundown plays through the car. The phone has already cached the audio.
- **Library**: generated shows, downloaded packs, and local WKTT captures.
- **Studio**: choose a show, length and modules; generate now or let the background producer do it.
- **Settings**: keys, voices, location, data sources, storage and explicit-content preferences.

The station is a network, not one show:

- *The Truth with Buck Cannon* — drive-time rant.
- *Guilty or Woke?* — call-in “legal” show where the host is always wrong.
- *The Wellness Grift* — fake medical and consumer advice.
- *The Deep Dive* — conspiracy show about something petty.
- *Hit the Wall* — sports rant hosted by a coach who has never won.

Recurring devices: Buck’s Fact Check, The Standards Department, fake sponsors, Caller Thunderdome.

## On-the-fly generation vs. pre-made packs

**Decision: generate on the phone, not on a server; cache aggressively.**

“On the fly” does not mean waiting for a 7B language model to write a 20-minute show at the moment the car starts. It means:

1. The phone builds a fresh show in the background while charging or on Wi-Fi.
2. A tap of **Generate now** does the same thing on demand.
3. Playback always uses finished, local audio, so tunnels and dead zones do not matter.
4. Weather and scores can be refreshed as short drops just before playback.
5. Ready-made Gitea packs are optional fallback/bonus content, not the primary pipeline.

Why not a fully local LLM:

- A phone-sized model is noticeably worse at long-form comedy, character voice, and fact discipline.
- It produces heat and battery drain and takes minutes per show.
- OpenAI scripts are effectively free at this scale with the available credits.

Why not cloud TTS for everything:

- Azure F0 is free up to 0.5M characters/month, roughly a daily 20-minute show.
- Beyond that, on-device TTS covers short live drops and offline fallback.
- It also gives a path around any cloud profanity filter.

## Pipeline

```text
Location ──> Open-Meteo ──┐
RSS feeds ──> fact sheet ──┼──> OpenAI script ──> standards pass ──> TTS ──> mix ──> cache ──> Media3
ESPN ──────> scoreboard ───┘                         │
                                                     └──> sources.json
```

### 1. Brief builder

- Weather: Open-Meteo current conditions and daily forecast for Home city, or a rounded phone location when enabled. ATN captures location only while in use. WorkManager uses a saved area up to 24 hours old and fetches current data at render time.
- Sports: ESPN public scoreboard endpoints for configured leagues. Scores only; no logos or article text.
- News: Google News RSS keeps room for up to four nearby stories when the national feed is full. Nearby searches use the phone's reverse-geocoded city where available, or Home city. Store headline, outlet, URL and publication time.
- Brief contains only verified facts, source links, and a “do not claim” list.

### 2. Script generator

- OpenAI Responses API with a structured JSON schema (`text.format` = `json_schema`, strict).
- One call produces a complete episode: station ID, cold open, news/monologue blocks, weather, sports, callers, a fictional ad, a Standards Department correction and a close.
- Output: title, segments (kind, speaker, text, voice role, speed) and the sources actually used.
- The prompt enforces a hard word budget, accurate headline use and the content hard stops. The Standards Department is a scripted character, not a moderation afterthought: it corrects one of Buck’s claims inside the show.
- Speech is calibrated at about 143 words per minute. A draft below 92% of the target gets up to two expansion passes; a draft over the hard limit gets a compression pass and a deterministic trim.
- Slots of 18 minutes or more are produced as two acts with disjoint headline sets and merged with a station transition. One completion reliably caps out around 17 minutes, so the two-act path is what makes a 20-minute show land at 19.6.
- A separate moderation pass is not part of the current pipeline; the hard stops live in the system prompt and are reviewed in [CONTENT-POLICY.md](CONTENT-POLICY.md).

### 3. Content guardrails

- No slurs, hate speech, threats, sexual content involving minors, sexual violence or jokes about recent mass-casualty events.
- No fabricated crimes, quotes or damaging claims about real people. Real public figures appear only in clearly hyperbolic opinion; for damaging claims the script uses fictional officials or institutions.
- Every real-world claim must trace to a fact in the brief. Headlines are attributed by outlet.
- Profanity is allowed in explicit mode; the app never bleeps or self-censors.

### 4. Voice adapters

| Adapter | Use | Cost | Notes |
|---|---|---|---|
| Azure Neural TTS | Main cast, broadcast quality | F0 free tier; $15/1M chars after | Test profanity behavior before relying on it |
| Kokoro-82M via JokobeeTTS | Default on-device engine, offline | Free | 92 MB model + 38 voices, 24 kHz, CPU |
| Piper / Android TTS | Future low-end fallback | Free | Not implemented yet |

The app talks to a `VoiceEngine` interface, so a voice can be swapped without changing the script format. Kokoro loads one acoustic session lazily per process and reuses it between shows; Azure uses the REST API with 24 kHz 16-bit mono PCM output.

See [offline voice evaluation](VOICE-EVALUATION.md) for the model shortlist and promotion criteria.

JokobeeTTS 1.1.0 ships a 92 MB quantized model inside its AAR. Its default `Tts.create(context)` reads that asset into a Java byte array, which overflows a normal Android heap. The app copies the asset to `filesDir/kokoro/` once and opens it with `Tts.create(context, env, path)`, so ONNX Runtime maps the weights natively. The path-based factory does not install the voice catalog, so the app assigns `VoiceCatalog.official(context)` explicitly. Synthesis uses a primitive float buffer instead of `ArrayList<Float>`; boxing would cost roughly 16 bytes per sample.

The debug APK bundles the weights so emulator tests are self-contained. The arm64 release APK omits them to stay well under Gitea/Cloudflare's 100 MB request limit. The Settings downloader streams the public `atn-radio-model` package into a temporary file, checks its exact size and SHA-256 in the same pass, and atomically installs it in `filesDir/kokoro/`. A process-wide lock reuses a completed download if another request arrives. The download has its own 15-minute call timeout instead of the 75-second API timeout.

### 5. Assembly

- Voice lines are appended into a streaming 24 kHz mono 16-bit WAV with short silences between segments.
- The WAV and script JSON are moved into `filesDir/shows/<id>/` and listed by `ShowStore`.
- Studio and the scheduled producer share one generation queue within the app process. This prevents simultaneous script charges and overlapping native speech jobs. The app checks for voice setup before requesting a paid script and deletes temporary WAV files on cancellation.
- The debug voice comparison runs a fixed script through the same renderer. It bypasses news and script generation so a voice change can be compared on identical input.
- Music beds, SFX, ducking and AAC/MP3 export are future work. The playout engine only needs the finished local file.

### 6. Playout

- Media3 `MediaSessionService` + ExoPlayer.
- Bluetooth metadata, play/pause, next/previous, steering-wheel controls.
- Optional “live” mode stitches a rundown and refreshes weather/scores at boundaries.
- Downloads and imports are ordinary media items with artwork and metadata.

### 7. Packs

- `packs/index.json` in the repo lists id, title, description, public ZIP URL, byte length, SHA-256 and show count.
- The app fetches the index, downloads the ZIP to its cache with progress, then checks the declared length and SHA-256.
- ZIP paths must match the pack layout. The app rejects more than 2,000 entries or 500 MiB of extracted data.
- The app validates every show's files and metadata in a staging directory before moving new shows into the library. Only newly installed shows get a `packId`. Existing show IDs are left untouched.
- Removing a pack deletes only shows with that `packId`.
- Packs are published as Gitea generic packages because release attachments reject `.apk` and Cloudflare caps request bodies at 100 MB. The pilot pack is 7.5 MB.

## Data model

```text
Station
  id, name, tagline, shows[]

Show
  id, title, host, description, defaultDuration, voices

Episode
  id, showId, title, createdAt, durationMs, explicit, source
  manifestPath, audioPath, sources[]
  packId (optional, set when installed from a public pack)

Segment
  id, kind (monologue|caller|ad|news|weather|sports|id|standards)
  speaker, text, startMs, endMs, audioPath, sfx[], music

Source
  outlet, headline, url, publishedAt, facts[], doNotClaim[]

Import
  id, title, artist, fileName, durationMs, sizeBytes, addedAt
```

## Cost model

| Item | Expected |
|---|---|
| OpenAI scripts | Covered by available credits; pennies per episode |
| Azure TTS | $0 on F0 up to ~20 half-hour episodes/month |
| Weather | $0 (Open-Meteo) |
| Sports | $0 (ESPN public scoreboard) |
| News | $0 (RSS) |
| Hosting | Existing Gitea |
| **Total** | **~$0–3/month**, under the $5 ceiling |

If a daily 30-minute show exceeds the Azure free tier, the overage is about $3–6/month; on-device TTS for ads/weather/scores keeps it under $5 without hurting the main cast.

## Security and privacy

- Keys live in Android Keystore-backed encrypted preferences, entered by the user.
- Keys are never committed to the public repo and never baked into the APK.
- The app calls providers directly. A proxy can be added later if key extraction becomes a concern.
- Imported WKTT audio stays in app-private storage and is never uploaded.
- Gitea stores code and optional packs only; generated personal shows stay on the phone unless the user exports them.

## Failure behavior

- No network: play the last cached show; mark live modules stale.
- TTS quota exhausted: switch configured segments to on-device voice; warn in Studio.
- Cloud profanity refusal: retry that line with the on-device voice, not a bleep.
- Bad script JSON: repair/retry once, then fall back to a cached evergreen segment.
- Missing location permission, disabled location services, or expired stored area: use Home city. Scheduled runs do not request background location.

## Roadmap

1. Scaffold, playback, WKTT import, demo. **Done.**
2. Encrypted settings, OpenAI script generation, strict schema. **Done.**
3. On-device Kokoro smoke test and full episode rendering. **Done.**
4. Weather + scores + RSS brief builder. **Done.**
5. Full episode generation and local WAV assembly. **Done; mix/SFX pending.**
6. Daily producer (WorkManager), notifications, storage cleanup. **Done; cleanup pending.**
7. Gitea pack downloader and release pipeline. **Done; more packs pending.**
8. Azure voice comparison, arm64 release APK, pilot pack and car testing. **Release APK and pilot pack done; Azure and car testing blocked.**
