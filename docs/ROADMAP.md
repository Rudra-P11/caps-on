# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, Samsung battery guidance), draggable floating control bubble + quick menu, locked/repositionable caption overlay | **Completed (v0.2.0-m2)** |
| **M3** | Startup permission wizard popup, `MediaProjection` foreground capture service, `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`/`GAME`/`UNKNOWN`), 16 kHz mono float32 resampler, 15s ring buffer, live Rust Silero VAD meter, DRM/blocked-app silence detector, optional mic fallback | **Completed (v0.3.0-m3)** |
| **M4** | Hugging Face model downloader (progress, HTTP Range resume, retry, storage stats, delete, TinyASR header verification), `TinyLID` automatic language identification, smart multi-language pack reuse, manual mid-session override, 10–15s buffered audio tracking | **Completed (v0.4.0-m4)** |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), 15s startup buffer backfill, CPU/beam/low-CPU/timeout settings, mid-session language switching, 1-tap select-language-and-download picker | **Completed (v0.6.0-m6)** |
| **M6** | Full caption & floating button appearance editor with live `AndroidView` preview, cinematic defaults, font/color/opacity/shadow/outline/background/layout controls, and floating bubble customization | **Completed (v0.6.0-m6)** |
| **M7** | Local transcript history, copy/delete, timestamped `.srt` subtitle export, advanced audio/ASR debug telemetry | Planned |

---

## Testing Milestones 5 & 6 on Your Physical Phone (Samsung Galaxy M31, Android 12)

1. Download **`CapsOn-arm64-v8a-apk`** (`CapsOn-v0.6.0-m6-arm64-v8a.apk`) from GitHub Actions and install it directly over your existing CapsOn install.
2. **Verify Overlay Stability**: Start **Floating Overlay** from Home (fixed Android 11/12 `WindowContext` initialization so starting overlay does not crash).
3. **Select Language & Download Model in 1 Tap**:
   - Open **Models** → tap **Select Language & Download Model** (or tap **Select Language / Model** on Home).
   - Search `"English"` (or any language like `"Hindi"`, `"Japanese"`, `"Spanish"`), tap **Get** (or tap the language row) to immediately select it and download its pack.
4. **Live Captions Test (YouTube / Video Player)**:
   - Play a video in YouTube/VLC, tap the **CC** bubble → **Start Live Captions**, and accept Android's capture prompt.
   - Confirm live captions appear in real time (finalized words + subtle italic provisional tail) in the lower subtitle overlay, and switch languages or tap **Re-detect Language** mid-video.
   - Also test **Auto-detect (TinyLID)** without pre-downloading a pack: watch CapsOn detect the language, buffer recent audio, auto-download the pack, backfill the buffered speech, and stream live captions.
5. **Caption & Button Customization Test (**Style** tab or **Caption Settings** in CC menu)**:
   - Adjust font family, size, bold/italic, text color/opacity, outline stroke, shadow, transparent background, corner radius, padding, width mode, top/bottom alignment, max lines, and floating button size/shape/color/opacity while watching the **LIVE PREVIEW** update instantaneously, then preview over a live video.

### What Remains for Milestone 7
- Local transcript history storage, viewer, copy/delete, `.srt` export using TinyASR word timestamps, and debug/diagnostic log panel.
