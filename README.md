# ATN Radio

**The American Truth Network** — a personal, satirical talk station for the car.

ATN is an Android app that plays original talk-radio comedy through Bluetooth or AUX. It can generate fresh shows on the phone from your OpenAI key, pull live weather, scores and headlines, and import your own WKTT captures for local playback.

> All the truth that’s fit to shout.

## Status

Early scaffold, building and installable:

- Native Android app (Kotlin, Jetpack Compose, Media3).
- Foreground `MediaSessionService` for Bluetooth/AUX playback and steering-wheel controls.
- 56-second original ATN demo, synthesized locally for pipeline testing.
- Local audio import through the system file picker (WKTT captures stay on the device).
- Station UI shell: Live, Library, Studio, Settings.
- Generation engine and real-data modules are next; they need API keys.

The demo voice is `espeak-ng`, not the final voice. It exists to prove the playback path.

## Build

Requirements:

- JDK 17 or newer (JDK 21 tested)
- Android SDK platform 35 and build-tools 35.0.0
- Android device with API 26+

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug APK is self-signed and suitable for sideloading. Release signing will be added before distributing outside this device.

## Architecture in one paragraph

The phone is the studio. A background producer pulls RSS headlines, Open-Meteo weather and ESPN scoreboards, builds a fact sheet, asks the OpenAI API for a structured script, synthesizes voices through an adapter (Azure Neural TTS, on-device Kokoro/Piper, or Android TTS), and caches the assembled show. Playback is local through Media3, so the car never waits on a model or a tunnel. Gitea hosts the public repo and optional ready-made packs; it is not required for daily playback.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/CONTENT-POLICY.md](docs/CONTENT-POLICY.md).

## Secrets

Never commit API keys. The app stores user-entered keys in Android Keystore-backed encrypted storage. The build machine uses `~/.config/atn/secrets.env` with mode `600`, which is outside the repository.

## License

Original ATN content and code are private until a license is chosen. WKTT audio is not included; the app only plays captures the user supplies.
