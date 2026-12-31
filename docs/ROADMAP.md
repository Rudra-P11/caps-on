# CapsOn Development Roadmap & Testing Guide

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| **M1** | Repo setup, signing secrets, CI APK pipeline, Kotlin/Compose UI shell, Rust JNI (`tinyasr` + `tinylid`), bundled core assets (`silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`) | **Completed (v0.1.0-m1)** |
| **M2** | Permission onboarding (`RECORD_AUDIO`, overlay, notifications, Samsung battery guidance), draggable floating control bubble + quick menu, locked/repositionable caption overlay | **Completed (v0.2.0-m2)** |
| **M3** | Startup permission wizard popup, `MediaProjection` foreground capture service, `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`/`GAME`/`UNKNOWN`), 16 kHz mono float32 resampler, 15s ring buffer, live Rust Silero VAD meter, DRM/blocked-app silence detector, optional mic fallback | **Completed (v0.3.0-m3)** |
| **M4** | Hugging Face model downloader (progress, HTTP Range resume, retry, storage stats, delete, TinyASR header verification), `TinyLID` automatic language identification, smart multi-language pack reuse, manual mid-session override, 10–15s buffered audio tracking | **Completed (v0.4.0-m4)** |
| **M5** | Real-time streaming `TinyASR` (`partial` + `commit` + `eou` + `tinypar`), buffered backfill processing, low-CPU/beam/thread tuning, mid-session language switching | Planned |
| **M6** | Full caption & floating button appearance editor with live preview and cinematic defaults | Planned |
| **M7** | Local transcript history, copy/delete, timestamped `.srt` subtitle export, advanced audio/ASR debug telemetry | Planned |

---

## Testing Milestone 4 on Your Physical Phone (Samsung Galaxy M31, Android 12)

1. Download **`CapsOn-arm64-v8a-apk`** (`CapsOn-v0.4.0-m4-arm64-v8a.apk`) from GitHub Actions and install it directly over Milestone 3.
2. **Model Manager Test (**Models** tab)**:
   - Verify total storage breakdown (`Core` + `Packs` + `Partial`).
   - If you bookmarked starter languages during onboarding, tap **Download Bookmarked Packs** (or tap download on any pack like `en-es-it-pt.tzf.gz`).
   - Test **Pause** mid-download and tap **Resume** (Play icon) to verify HTTP Range resumption, then verify it unpacks and shows `Verified TinyASR codes: ...` upon completion.
   - Test deleting a downloaded pack and verifying storage updates immediately.
3. **Automatic Language Identification (`TinyLID`) & Smart Reuse Test**:
   - Delete all packs (or leave only `en-ru-uk.tzf.gz`), make sure **Automatic Language ID (TinyLID)** and **Auto-download Missing Packs** are ON, start audio capture, and play an English, Hindi, or Japanese video on YouTube.
   - Watch **Detected Language** update automatically after ~1.5–2s of speech (showing top-3 confidence percentages!).
   - If no matching pack is installed, confirm CapsOn automatically starts downloading the default pack while reporting buffered audio seconds in both Home and the Subtitle Overlay; if a compatible pack (e.g. `en-ru-uk.tzf.gz`) *is* installed, confirm it **reuses** it without downloading a duplicate.
4. **Mid-Session Language Switch & Re-detect Test**:
   - Tap **Change Language** on Home or **Re-detect Language (TinyLID)** in the floating CC menu while capture is running.

### What Is Intentionally Incomplete in Milestone 4
- Live streaming ASR decoding (`TinyASR` partial + committed captions) and backfilling the 10–15s startup buffer into text arrive in **Milestone 5**.
