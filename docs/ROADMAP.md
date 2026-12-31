# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, Samsung battery guidance), draggable floating control bubble + quick menu, locked/repositionable caption overlay | **Completed (v0.2.0-m2)** |
| **M3** | Startup permission wizard popup, `MediaProjection` foreground capture service, `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`/`GAME`/`UNKNOWN`), 16 kHz mono float32 resampler, 15s ring buffer, live Rust Silero VAD meter, DRM/blocked-app silence detector, optional mic fallback | **Completed (v0.3.0-m3)** |
| **M4** | Hugging Face model downloader (progress, HTTP Range resume, retry, storage stats, delete, TinyASR header verification), `TinyLID` automatic language identification, smart multi-language pack reuse, manual mid-session override, 10–15s buffered audio tracking | **Completed (v0.4.0-m4)** |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), startup buffer backfill, CPU/beam/low-CPU/timeout settings, big-core CPU affinity pinning, mid-session language switching, 1-tap select-language-and-download picker | **Completed (v0.6.3-m6)** |
| **M6** | Full caption & floating button appearance editor with live `AndroidView` preview, single-line (3–5 words) & 2-line rolling modes, font/color/opacity/shadow/outline/background/layout controls, and floating bubble customization | **Completed (v1.0.0)** |
| **M7** | Local transcript history viewer, copy/share/delete controls, `.txt` and `.srt` export using TinyASR recognition word timestamps, capture privacy controls, and diagnostic logging | **Completed (v1.0.0)** |

---

## Release Testing Guide (`v1.0.0`)

1. Download **`CapsOn-arm64-v8a-apk`** (`CapsOn-v1.0.0-arm64-v8a.apk`) from GitHub Actions and install it over any earlier CapsOn build (`versionCode 10`).
2. **Language Management & Deletion (Home / Models)**:
   - English is set as the default language at the top of **Select Language & Model** (`en-es-it-pt.tzf.gz`, 30.7 MiB single download), with other languages listed alphabetically.
   - Tap **Get** / **Resume** to download any pack with live in-dialog progress, or tap the trash icon anytime to delete downloaded packs.
3. **Single-Line vs Multi-Line Subtitles (Style tab)**:
   - Open **Style** → tap **Single-Line (3–5 words)** preset (or select **1 Line (3–5 words)** under **Display Lines**) for steady whole-word horizontal flow, or choose **2 Lines** / **3 Lines** for rolling multi-line captions.
4. **Live Captions & History + `.srt` Export (History tab)**:
   - Run live captions over any video/movie/podcast and tap **Stop** (or tap **Save Now** during a live session).
   - Open **History** to read the saved transcript, switch between **Transcript Text** and **.SRT Subtitles** (built directly from TinyASR word timestamps), copy, share, save `.srt` / `.txt` files, or delete entries.
5. **Diagnostics & Privacy (Settings tab)**:
   - Toggle **Save Transcript History Locally**, adjust audio usages / ASR performance options, or open **Debug Info & Diagnostics → Show Logs / Copy Report** to inspect device runtime telemetry and RTF.

### Known Platform Limitations Preserved Honestly
- Android's `AudioPlaybackCapture` OS security restricts DRM-protected streams (Widevine L1) and apps that opt out via `allowAudioPlaybackCapture="false"`, returning silent PCM (CapsOn explicitly flags silence instead of faking captions; optional Microphone Fallback is available when audio plays through device speakers).
- Android 14+ requires fresh single-use `MediaProjection` consent once a stopped session releases projection tokens.
