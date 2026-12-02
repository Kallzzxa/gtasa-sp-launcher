# GTA SA SP

A single-player Android launcher for **GTA: San Andreas Android v2.10** — no SA-MP, no server browser, no Google Play license/expansion check.

It runs the game's `libGTASA.so` (built from source with [Almamu/gtasa-android-matching](https://github.com/Almamu/gtasa-android-matching), byte-identical to the stock v2.10 library) in offline story mode, with the game data installed as loose files. Forked from [Kallzzxa/samp](https://github.com/Kallzzxa/samp).

> See [NOTICE](NOTICE) for copyright, third-party component, and compliance statements.

## How it works

- The launcher shows the game-data status and a **Play** button that starts the game activity directly in offline mode (New Game / Load Game menu).
- Game data is installed into the app's external files directory (`Android/data/com.sampmobile.gtasa.sp/files/`), either:
  - **Download Game Data** — downloads `files.zip` from MediaFire in-app (the direct download link is resolved from the file page at runtime, since MediaFire links are temporary) and streams it straight into the data directory, or
  - **Import Game Data (.zip)** — pick a local `files.zip` with the system file picker.
- Settings (graphics, controls, HUD, …) are available from the launcher and from the in-game menu.

## Build

Every push to `main` builds a debug APK with GitHub Actions (`.github/workflows/build-debug.yml`) and publishes it as a `debug-build-N` release. The VM cannot run Gradle, so all builds go through CI.

## Notes

- `libGTASA.so` (`arm64-v8a` + `armeabi-v7a`) is bundled in this repository, built from source and verified byte-identical to the stock v2.10 library (SHA-256 checked against the original).
- Game data files (`files.zip`) are **not** included in this repository; download or import your own copy.
- Licensed under **GNU GPL v3.0** (see [LICENSE](LICENSE)).
