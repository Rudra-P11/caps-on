# CapsOn Privacy Policy

**Effective Date:** January 1, 2027  
**Application ID:** `com.capson.app`

CapsOn is an offline-first live subtitle and media captioning app. Your privacy is a core architectural principle of the app:

## 1. Local On-Device Audio & Speech Processing
- **No Audio Uploads:** All device playback audio (`MediaProjection` / `AudioPlaybackCapture`), microphone fallback audio, and local video/audio file decoding are processed strictly **on your Android device** using local `TinyASR`, `TinyLID`, `Silero VAD`, and `TinyPAR` engines.
- **No Third-Party Transcription Servers:** CapsOn never uploads, streams, logs, or shares your captured audio or speech to external servers, analytics SDKs, or advertising networks.

## 2. Network Usage
- Network connectivity (`INTERNET`) is used **solely** when downloading optional offline speech recognition model packs (`.tzf.gz`) requested or triggered automatically by your language settings from Hugging Face (`TelegramMessenger/TinyASR`).
- Once downloaded, all speech recognition and movie subtitle generation work completely offline.

## 3. Local Storage & User Control
- Generated transcripts, `.srt` subtitle projects, and appearance settings are stored locally inside the app's private storage on your device.
- You can inspect, edit, export, disable automatic history saving, or permanently delete any transcript or downloaded model at any time inside CapsOn.

## 4. Permissions Transparency
- **Microphone (`RECORD_AUDIO`)**: Required by Android for internal audio playback capture and optional speaker-mic fallback.
- **Floating Overlay (`SYSTEM_ALERT_WINDOW`)**: Optional permission allowing subtitles and the floating control button to appear above other apps.
- **Notifications (`POST_NOTIFICATIONS`)**: Displays active foreground playback/caption status and quick pause/stop controls.
- **Media Access (System Document Picker)**: Grants read access only to the specific video or audio files you choose to caption.

## 5. Contact
For questions or issues regarding CapsOn, please visit the project repository: https://github.com/Rudra-P11/caps-on
