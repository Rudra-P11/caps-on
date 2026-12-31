# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, Samsung battery guidance), draggable floating control bubble + quick menu, locked/repositionable caption overlay | **Completed (v0.2.0-m2)** |
| **M3** | `MediaProjection` foreground service, `AudioPlaybackCaptureConfiguration`, 16 kHz mono float32 resampler, DRM/blocked-app silence detector, optional mic fallback | Planned |
| **M4** | Hugging Face model downloader (progress, resume, storage, delete, smart multi-language pack reuse), `TinyLID` auto-detection, 10–15s startup audio buffering | Planned |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), low-CPU/beam/thread tuning, mid-session language switching | Planned |
| **M6** | Full caption & floating button appearance editor with live preview and cinematic defaults | Planned |
| **M7** | Local transcript history, copy/delete, timestamped `.srt` subtitle export, advanced audio/ASR debug telemetry | Planned |

---

## Testing Milestone 2 on Your Physical Phone (Samsung Galaxy M31, Android 12)

1. Download the signed APK (`CapsOn-v0.2.0-m2-arm64-v8a.apk`) from the latest `CapsOn-arm64-v8a-apk` GitHub Actions artifact and install it **directly over Milestone 1** (verify your saved starter language choices remain intact!).
2. On **Home → Permissions & Device Setup**:
   - Grant **Display over other apps** (`SYSTEM_ALERT_WINDOW`) and **Audio capture permission** (`RECORD_AUDIO`) and confirm each turns **Granted** upon returning to CapsOn.
   - Optionally tap **App Battery Info** → **Battery** → **Unrestricted** (recommended on Samsung One UI).
3. On **Home → Floating Button & Subtitle Overlay**, tap **Start Floating Overlay**.
4. Switch into **YouTube, VLC, Chrome, or another video app**:
   - Verify the **CC** floating bubble and lower-screen subtitle preview box stay visible over the video app.
   - Verify in **locked mode** (default), taps on play/pause/seekbars pass straight through cleanly (Android 12 touch occlusion respected).
   - Rotate to **full-screen landscape video** and confirm both the bubble and subtitle preview resize and remain on screen.
   - Tap the **CC** bubble → test **Move Caption Position** (drag the subtitle box anywhere, then tap **Lock**), **Hide Caption Overlay** / **Show Caption Overlay**, **Hide Floating Button** (then restore it via the persistent notification's **Show Button** action or from Home), and **Stop Overlay**.

### What Is Intentionally Incomplete in Milestone 2
- Live `MediaProjection` system audio capture & silence/DRM detection (Milestone 3)
- TinyASR `.tzf.gz` pack downloading & live `TinyLID` speech identification (Milestone 4)
- Live speech-to-text streaming captions (Milestone 5)
