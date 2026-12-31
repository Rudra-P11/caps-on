# CapsOn

System-wide, offline, real-time Android live captions powered by [TinyASR](https://github.com/dkaraush/tinyasr) and [TinyLID](https://huggingface.co/TelegramMessenger/TinyASR).

- **Local-only inference**: All voice activity detection (`Silero VAD`), spoken language identification (`TinyLID`), paragraph formatting (`TinyPAR`), and speech recognition (`TinyASR` INT4 Zipformer/Zapformer) run locally on-device (`arm64-v8a`) via Rust + JNI.
- **Zero audio uploads**: Network connectivity is used solely to download language packs on demand.
- **Android 11–15 (`minSdk 30`, `targetSdk 35`)**: Built with Kotlin, Jetpack Compose, Material 3, and Rust (`cargo-ndk`).

See:
- [docs/ROADMAP.md](docs/ROADMAP.md) — Milestone progress and device test guide
- [docs/ANDROID_LIMITATIONS.md](docs/ANDROID_LIMITATIONS.md) — OS capture, DRM, and Android 12–15 constraints
- [docs/SIGNING_KEYSTORE.md](docs/SIGNING_KEYSTORE.md) — CI signing setup and keystore recovery procedure
