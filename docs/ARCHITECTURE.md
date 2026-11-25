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

- Weather: Open-Meteo current conditions and daily forecast for the device location. No key.
- Sports: ESPN public scoreboard endpoints for configured leagues. Scores only; no logos or article text.
- News: RSS/Atom feeds and Google News RSS. Store headline, outlet, URL, publication time and a short extract. Never reproduce the article.
- Brief contains only verified facts, source links, and a “do not claim” list.

### 2. Script generator

- OpenAI Responses API with a structured JSON schema.
- Two passes: writers’ room (candidate jokes) and showrunner (select, order, trim).
- Output: segments with speaker, text, delivery notes, SFX cues, music cues and estimated duration.
- The Standards Department is a scripted character, not a moderation afterthought: it corrects Buck’s false claims inside the show.

### 3. Standards pass

- OpenAI moderation as an advisory signal.
- Hard rules in code: no slurs, no sexual content involving minors, no threats, no fabricated crimes about real people, no jokes about recent mass-casualty events.
- Every real-world claim must trace to a fact in the brief.

### 4. Voice adapters

| Adapter | Use | Cost | Notes |
|---|---|---|---|
| Azure Neural TTS | Main cast, broadcast quality | F0 free tier; $15/1M chars after | Test profanity behavior early |
| Kokoro 82M (ONNX) | On-device fallback, explicit lines, offline | Free | ~50 voices, good quality, CPU |
| Piper | Low-end devices, short drops | Free | Smaller/faster, more robotic |
| Android TTS | Last-resort offline | Free | Device-dependent |

The app talks to an interface, so a voice can be swapped without changing the script format. Cache synthesized lines by hash of voice + style + text.

### 5. Assembly

- Decode voice lines to PCM.
- Insert silence, SFX, music beds and ducking.
- Encode a segment or a full show to AAC/MP3.
- Write a manifest with segments, timings, sources and content rating.

For the first release, assembly can be a simple offline mixer; the playout engine only needs finished segment files.

### 6. Playout

- Media3 `MediaSessionService` + ExoPlayer.
- Bluetooth metadata, play/pause, next/previous, steering-wheel controls.
- Optional “live” mode stitches a rundown and refreshes weather/scores at boundaries.
- Downloads and imports are ordinary media items with artwork and metadata.

## Data model

```text
Station
  id, name, tagline, shows[]

Show
  id, title, host, description, defaultDuration, voices

Episode
  id, showId, title, createdAt, durationMs, explicit, source
  manifestPath, audioPath, sources[]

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
- Missing location permission: use the last known location or a configured home city.

## Roadmap

1. Scaffold, playback, WKTT import, demo. **Done.**
2. Encrypted settings, OpenAI script generation, script preview.
3. TTS smoke test: Azure vs. on-device, explicit sample.
4. Weather + scores + RSS brief builder.
5. Full episode generation and local mixing.
6. Daily producer (WorkManager), notifications, storage cleanup.
7. Gitea pack downloader and release pipeline.
8. Pilot pack and car testing.
