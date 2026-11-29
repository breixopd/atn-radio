# ATN Radio

**The American Truth Network** — a personal, satirical talk station for the car.

ATN is an Android app that plays original talk-radio comedy through Bluetooth or AUX. It generates fresh shows on the phone from an OpenAI key, pulls live weather, scores and headlines, and imports your own WKTT captures for local playback.

> All the truth that’s fit to shout.

## Status

Working prototype, built and installable:

- Native Android app (Kotlin, Jetpack Compose, Media3), API 26+.
- On-demand and background episode generation:
  - Open-Meteo weather for the home city or an opted-in phone location.
  - ESPN public scoreboards for NFL, college football, NBA, NHL and MLB.
  - Google News RSS headlines, with source links.
  - OpenAI Responses API with a strict episode JSON schema.
  - On-device Kokoro-82M through JokobeeTTS 1.1.0 (Apache-2.0, fully offline).
  - Optional Azure Neural TTS adapter for the premium demo.
  - 24 kHz mono WAV rendering into app-private storage.
- Offline playback through a foreground `MediaSessionService`. Bluetooth/AUX and steering-wheel controls still need a test in a real car.
- Local audio import through the system file picker. WKTT captures stay on the device.
- Public show packs: browse the Gitea-hosted index in **Library → Packs**, download a ZIP, verify its SHA-256 and install complete shows. Remove a pack to reclaim its space.
- API keys encrypted with a non-exportable Android Keystore AES/GCM key.
- Optional daily generation around 6:00 AM through WorkManager. It waits for a network connection and skips generation if a manually made episode is already ready that day.
- Station UI: Live, Library, Studio, Settings.

The 56-second starter demo still uses `espeak-ng`; generated shows use Kokoro or Azure.

## First run

1. Install the APK on the phone.
2. Open **Settings → Voice → Download voice model**. The release APK downloads the 92 MB Kokoro weights once from the public Gitea package registry and verifies their SHA-256. Debug builds already bundle the model, so this step only appears when it is missing.
3. Open **Settings → Script engine**, paste an OpenAI API key, keep `gpt-5.4-mini`, and save.
4. Optional: [set up Azure Speech](#optional-azure-voice-comparison), then enter the Speech key and region under **Settings → Voice**. Otherwise leave **On-device** selected.
5. Set the home city, show length, explicit-language preference and live-data switches. For local news and weather while traveling, turn on **Use phone location** and allow location while using ATN.
6. Open **Studio → Generate show**. The first on-device run loads the Kokoro model, so give it a few minutes and keep the app open.
7. Play the finished show from Studio or Live. Audio is local; Bluetooth/AUX works normally.

Location is optional. **Use phone location** requests permission only while ATN is in use. ATN keeps one rounded area and city on the phone for up to 24 hours of reuse; manual generation tries to refresh it, while scheduled generation uses the saved area and still fetches fresh feeds. When location is disabled, permission is denied, or the saved area is stale, the show uses Home city. Turning the ATN setting off clears the saved area. The forecast provider receives rounded coordinates; news search receives a city or region; the script provider receives the place name and weather summary, never coordinates.

### Optional Azure voice comparison

1. Create an Azure subscription at [Azure Free](https://azure.microsoft.com/free/) if you don't have one.
2. In the [Azure portal](https://portal.azure.com/), search for **Speech services** and create a **Speech** resource. Select **Free F0** for the comparison. [Microsoft lists 500,000 neural TTS characters per month on F0](https://azure.microsoft.com/pricing/details/speech/).
3. Open the resource's **Keys and Endpoint** page. Use **KEY 1** and the resource's region identifier (for example, `eastus`, not the endpoint URL). Use a dedicated test resource when sharing access for a preview.

## Packs

**Library → Packs** reads the public index at `packs/index.json` and lists ready-made shows. Each pack is a ZIP laid out as `shows/<show-id>/{meta.json,script.json,show.wav}`. The app checks the declared byte length and SHA-256, rejects unsafe paths and oversized archives, and copies complete shows into private storage. Removing a pack deletes only the shows it installed.

Two launch packs are published:

| Pack | Show | Length |
| --- | --- | --- |
| `pilot-2026-11` | Parades, Power, and the Damn Tides | 3:30 |
| `weekend-2026-11` | Parade Money and the Budget Deadlock | 3:46 |

```text
https://git.breixopd.space/api/packages/brei-bcb22a9e/generic/atn-radio-packs/pilot-2026-11/pilot-2026-11.zip
https://git.breixopd.space/api/packages/brei-bcb22a9e/generic/atn-radio-packs/weekend-2026-11/weekend-2026-11.zip
```

To publish a pack, generate a show, pull its directory from the device, then build and upload the ZIP:

```bash
python3 tools/make_pack.py \
  --show /path/to/show \
  --id my-pack-2026-12 \
  --title "My Pack" \
  --description "One original ATN episode." \
  --url https://git.example/api/packages/owner/generic/atn-radio-packs/my-pack-2026-12/my-pack-2026-12.zip \
  --out /tmp/packs
```

Upload the ZIP as a Gitea generic package, add the printed entry to `packs/index.json`, and commit it. The app trusts the index, so review every pack before publishing; a pack can contain any audio the index points at.

## Build

Requirements:

- JDK 17 or newer (JDK 21 tested)
- Android SDK platform 35, build-tools 35.0.0 and platform-tools
- Android device or emulator with API 26+

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug APK is self-signed and suitable for sideloading. It is large (~205 MB) because it contains four ONNX Runtime ABIs plus the bundled Kokoro model and voices.

### Release APK

[Download the signed 0.1.1 APK](https://git.breixopd.space/api/packages/brei-bcb22a9e/generic/atn-radio-app/0.1.1/atn-radio-0.1.1.apk?download=750c7db2) from Gitea. It can update the signed 0.1.0 release in place. The arm64 release passes the 16 KiB APK and native-library alignment checks.

To try ATN without API keys or a voice-model download, install the pilot under **Library → Packs** and play it from **Studio**.

Download it on an arm64 phone and open it with the system installer. The release build omits the 92 MB Kokoro weights to stay under the hosting limit. Download the weights in Settings from the public Gitea generic package `atn-radio-model/1.1.0`; the app checks a pinned SHA-256 before installing them. The APK is signed when a keystore properties file exists at `~/.config/atn/keystore.properties` (or the path in `ATN_KEYSTORE_PROPERTIES`):

```properties
storeFile=/absolute/path/to/atn-release.jks
storePassword=…
keyAlias=atn
keyPassword=…
```

```bash
./gradlew assembleRelease
# app/build/outputs/apk/release/app-release.apk
```

Keep the keystore and properties file outside the repository; both are ignored by `.gitignore`. Without them Gradle produces an unsigned release APK.

See [build hosting](docs/BUILD-HOSTING.md) for direct cloud terminals and compute with free allowances.

## Cost

- OpenAI scripts: roughly $0.01–0.03 per episode with `gpt-5.4-mini` at current usage.
- On-device Kokoro: free, no network.
- Azure Neural TTS: F0 includes 0.5M neural characters per month. A 4-minute episode is roughly 6,000 characters.
- Weather, scores, headlines, hosting: free public endpoints and the existing Gitea server.
- No server, database or subscription is required.

## Test harness

The debug build contains `DebugPipelineActivity`, a headless-ish pipeline test that seeds a key, generates a show and logs progress, timings and the output path under the `ATN_TEST` logcat tag. See [docs/TESTING.md](docs/TESTING.md).

## Architecture

The phone is the studio. A background producer pulls headlines, weather and scores, builds a fact sheet, asks the OpenAI API for a structured script, synthesizes voices through an adapter, and caches the assembled show. Playback is local through Media3, so the car never waits on a model or a tunnel. Gitea hosts the public repo and optional ready-made packs; it is not required for daily playback.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/CONTENT-POLICY.md](docs/CONTENT-POLICY.md).

## Secrets

Never commit API keys. The app stores user-entered keys in Android Keystore-backed encrypted storage. The build machine uses `~/.config/atn/secrets.env` with mode `600`, outside the repository. The debug test activity accepts a key through an intent extra; use it only on a test device.

## License

MIT. WKTT audio is not included; the app only plays captures the user supplies. ATN characters and scripts are original satire.
