# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, battery guidance), draggable floating control bubble, locked/repositionable caption overlay | Planned |
| **M3** | `MediaProjection` foreground service, `AudioPlaybackCaptureConfiguration`, 16 kHz mono float32 resampler, DRM/blocked-app silence detector, optional mic fallback | Planned |
| **M4** | Hugging Face model downloader (progress, resume, storage, delete, smart multi-language pack reuse), `TinyLID` auto-detection, 10–15s startup audio buffering | Planned |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), low-CPU/beam/thread tuning, mid-session language switching | Planned |
| **M6** | Full caption & floating button appearance editor with live preview and cinematic defaults | Planned |
| **M7** | Local transcript history, copy/delete, timestamped `.srt` subtitle export, advanced audio/ASR debug telemetry | Planned |

---

## Testing Milestone 1 on Your Physical Phone (Samsung Galaxy M31, Android 12)

1. Download the signed APK artifact (`CapsOn-m1-v0.1.0-arm64-v8a.apk`) from the GitHub Actions workflow run under the **Actions** tab of `Rudra-P11/caps-on`.
2. Install the APK on your Galaxy M31 (`arm64-v8a`, Android 12).
3. On first launch, test the optional **Starter Language Picker** (select any starter languages or tap **Skip (Auto-detect)**).
4. On the **Home** tab:
   - Verify **Device & Permission Readiness** displays your Samsung Galaxy M31, Android 12 (API 31/32), and `arm64-v8a supported`.
   - Tap **Run Native Engine Self-Test** in the **Native TinyASR & TinyLID Engine** card.
   - Verify it unpacks `silero_vad.onnx`, `tinylid.bin`, and `tinypar.tpar` cleanly and reports:
     - `TinyASR API Version: v10`
     - `TinyLID (78 langs, VAD=true)`
     - `TinyPAR TPAR4` and real elapsed inference time in milliseconds.
5. Check **Models**, **Style**, **History**, and **Settings** tabs to verify navigation, the 38-pack TinyASR catalog search, and the signing SHA-256 certificate details.

### What Is Intentionally Incomplete in Milestone 1
- Floating overlay window & draggable bubble (Milestone 2)
- System audio playback capture & `MediaProjection` service (Milestone 3)
- Language pack downloading & live `TinyLID` detection on captured audio (Milestone 4)
- Live caption generation (Milestone 5)
