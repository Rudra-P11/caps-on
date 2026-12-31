# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, Samsung battery guidance), draggable floating control bubble + quick menu, locked/repositionable caption overlay | **Completed (v0.2.0-m2)** |
| **M3** | Startup permission wizard popup, `MediaProjection` foreground capture service, `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`/`GAME`/`UNKNOWN`), 16 kHz mono float32 resampler, 15s ring buffer, live Rust Silero VAD meter, DRM/blocked-app silence detector, optional mic fallback | **Completed (v0.3.0-m3)** |
| **M4** | Hugging Face model downloader (progress, HTTP Range resume, retry, storage stats, delete, TinyASR header verification), `TinyLID` automatic language identification, smart multi-language pack reuse, manual mid-session override, 10–15s buffered audio tracking | **Completed (v0.4.0-m4)** |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), startup buffer backfill, CPU/beam/low-CPU/timeout settings, big-core CPU affinity pinning, mid-session language switching, 1-tap select-language-and-download picker | **Completed (v0.6.3-m6)** |
| **M6** | Full caption & floating button appearance editor with live `AndroidView` preview, single-line (3–5 words) & 2-line rolling modes, font/color/opacity/shadow/outline/background/layout controls, and floating bubble customization | **Completed (v1.1.0)** |
| **M7** | Local transcript history viewer, copy/share/delete controls, `.txt` and `.srt` export using TinyASR recognition word timestamps, capture privacy controls, diagnostic logging, and public consumer UI polish | **Completed (v1.1.0)** |

---

## Public Release Highlights (`v1.1.0`)

1. Download **`CapsOn-arm64-v8a-apk`** (`CapsOn-v1.1.0-arm64-v8a.apk`) from GitHub Actions.
2. **Non-blocking Overlay Support (Android 13–15 Sideload Ready)**: CapsOn never traps users behind `Display over other apps`, refreshes Android's async AppOps permission state cleanly after Settings returns, guides users to **App Info → ⋮ → Allow restricted settings** if sideloaded, and includes an expandable in-app **Live Reader (Theater Mode)** right on Home.
3. **1-Tap Live Captions + Model Pre-Warming**: Starting capture pre-warms the selected language pack while Android's system consent prompt is displayed so subtitles stream with minimal latency.
4. **75 Offline Languages + Single-Line & Multi-Line Subtitles + History & `.srt` Export**: Pick, pause/resume, or delete packs anytime, switch seamlessly between **1-Line (3–5 words)** and **2–4 Line** subtitles, and copy/share/export local transcripts with exact recognition timestamps.

### Known Platform Limitations Preserved Honestly
- Android's `AudioPlaybackCapture` OS security restricts DRM-protected streams (Widevine L1) and apps that opt out via `allowAudioPlaybackCapture="false"`, returning silent PCM (CapsOn explicitly flags silence instead of faking captions; optional Microphone Fallback is available when audio plays through device speakers).
- Android 14+ requires fresh single-use `MediaProjection` consent once a stopped session releases projection tokens.
