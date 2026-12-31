# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, Samsung battery guidance), draggable floating control bubble + quick menu, locked/repositionable caption overlay | **Completed (v0.2.0-m2)** |
| **M3** | Startup permission wizard popup, `MediaProjection` foreground capture service, `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`/`GAME`/`UNKNOWN`), 16 kHz mono float32 resampler, 15s ring buffer, live Rust Silero VAD meter, DRM/blocked-app silence detector, optional mic fallback | **Completed (v0.3.0-m3)** |
| **M4** | Hugging Face model downloader (progress, resume, storage, delete, smart multi-language pack reuse), `TinyLID` auto-detection, 10–15s startup audio buffering | Planned |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), low-CPU/beam/thread tuning, mid-session language switching | Planned |
| **M6** | Full caption & floating button appearance editor with live preview and cinematic defaults | Planned |
| **M7** | Local transcript history, copy/delete, timestamped `.srt` subtitle export, advanced audio/ASR debug telemetry | Planned |

---

## Testing Milestone 3 on Your Physical Phone (Samsung Galaxy M31, Android 12)

1. Download **`CapsOn-arm64-v8a-apk`** (`CapsOn-v0.3.0-m3-arm64-v8a.apk`) from GitHub Actions and install it directly over Milestone 2.
2. **Startup Permission Setup Popup**: Because `RECORD_AUDIO` wasn't granted yet, CapsOn opens a guided popup on start so you can grant Audio Capture (and optionally Unrestricted Background Running) right from the popup with 1 tap.
3. **Internal Audio Capture Test (from Home or Floating CC Bubble)**:
   - Start the Floating Overlay, open **YouTube or VLC**, play a video with spoken speech, tap the **CC** bubble → **Start Audio Capture**, and accept Android's system capture consent prompt.
   - Verify the **CC** bubble turns **green** when speech is spoken and **blue** during non-speech, and return to **Home** (or read the overlay card) to see live **Audio Level (RMS)**, **Silero VAD Speech Probability (%)**, `48000 Hz → 16000 Hz`, and `15s Ring Buffer` filling up.
4. **Pause vs. Stop Test**:
   - Tap the **CC** bubble → **Pause Capture** (capture pauses and CPU drops, while `MediaProjection` consent stays alive) → tap **Resume Capture** and confirm it resumes immediately without re-prompting.
   - Tap **Stop Audio Capture** and confirm it releases `MediaProjection` completely.
5. **DRM / Blocked-App Silence Test**:
   - Play audio in an app that blocks capture (e.g., Netflix/Widevine DRM stream) while internal capture is active; verify CapsOn detects sustained zero-PCM and warns **"Audio capture blocked by active app or DRM"**.
6. **Optional Microphone Fallback Test**:
   - In **Settings**, toggle on **Optional Microphone Fallback**, verify the acoustic feedback/quality warning, and confirm starting capture uses the mic instead of `MediaProjection`.

### What Is Intentionally Incomplete in Milestone 3
- TinyASR `.tzf.gz` pack downloading & `TinyLID` automatic spoken-language detection (Milestone 4)
- Live speech-to-text captions (Milestone 5)
