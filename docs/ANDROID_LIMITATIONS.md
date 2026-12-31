# Android Platform Limitations & Behavior Notes

CapsOn targets **Android 11 (API 30)** through **Android 15 (API 35)** on `arm64-v8a` devices (primary validation device: Samsung Galaxy M31 running Android 12 / One UI). The restrictions below are enforced by Android OS and cannot be bypassed:

## 1. Internal Audio Playback Capture (`AudioPlaybackCaptureConfiguration`)
- **Opt-out & DRM Apps**: Android allows any application to block internal audio capture via `android:allowAudioPlaybackCapture="false"` or `AudioManager.setAllowedCapturePolicy()`. Widevine/DRM-protected video streams (e.g., Netflix, Prime Video, Disney+) also block capture at the OS audio mixer level. When blocked, Android delivers **all-zero silent PCM buffers** rather than throwing an error. CapsOn detects sustained zero-PCM while media playback is active and alerts the user instead of faking capture.
- **Excluded Audio Usages**: Android restricts playback capture to `USAGE_MEDIA`, `USAGE_GAME`, and `USAGE_UNKNOWN`. Voice calls (`USAGE_VOICE_COMMUNICATION`), alarms, and ringtones cannot be captured.
- **Profile Isolation**: Work-profile apps cannot be captured from a personal-profile session and vice versa.
- **`RECORD_AUDIO` Requirement**: Android requires holding `RECORD_AUDIO` runtime permission to instantiate `AudioRecord` even when capturing internal playback rather than microphone audio.

## 2. `MediaProjection` Consent & Lifecycle (Android 11–15)
- **Android 14+ Single-Use Consent**: Starting in Android 14 (API 34), `MediaProjection` consent tokens cannot be persisted or reused once stopped. Every fresh capture session requires user approval via the system prompt.
  - **Pause/Hide** keeps the active `MediaProjection` session alive where Android permits while halting ASR CPU work.
  - **Stop** fully releases `MediaProjection` and tears down the foreground service.
- **Revocation**: If the user revokes projection from System Quick Settings or system policies stop it, `MediaProjection.Callback.onStop()` terminates capture cleanly.

## 3. Floating Overlay & Touch Security (Android 12–15+)
- **Android 13–15 Sideloaded Restricted Settings**: When an APK is installed directly outside an app store (sideloaded), Android 13+ restricts sensitive permissions such as **Display over other apps** (`SYSTEM_ALERT_WINDOW`) until enabled via **App Info → top-right ⋮ menu → Allow restricted settings** (Play Store distributions do not encounter this restriction). CapsOn never blocks live captioning behind overlay permission—users can capture and read live captions directly inside the Home **Live Subtitle Reader** / **Theater Mode** even if floating overlay is restricted, and `OverlayService` validates window attachment gracefully rather than hard-failing on stale `Settings.canDrawOverlays()` reads.
- **Untrusted Touch Occlusion (Android 12+)**: Android 12 (API 31) introduced strict touch-pass-through protections against obscured windows. Keeping the subtitle overlay **locked by default** with `FLAG_NOT_TOUCHABLE` ensures video controls remain responsive underneath, while an explicit **Reposition Mode** temporarily unlocks dragging.

## 4. OEM Background Policies (Samsung One UI, etc.)
- Samsung One UI ("Sleeping apps" / "Deep sleeping apps") and similar OEM battery managers may restrict long-running background overlays or foreground services. CapsOn surfaces battery optimization status and links to system settings without requiring intrusive background hacks.

## 5. Offline Speech Recognition (`TinyASR` & `TinyLID`)
- **Single-Language Sessions**: `TinyASR` processes one language per active `Session`. Mid-stream language switches create a new `Session` (and load a different `.tzf` model pack if needed).
- **16 kHz Mono Float32 Input**: Captured device audio (typically 44.1/48 kHz PCM-16) is downmixed and resampled locally before inference.
- **Privacy**: Audio is never uploaded to any external server. Network access is strictly limited to on-demand model pack downloads from `TelegramMessenger/TinyASR` on Hugging Face.
