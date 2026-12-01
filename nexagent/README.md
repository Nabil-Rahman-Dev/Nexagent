# NexAgent — Non-Root Multi-Agent Android AI Personal Operator

NexAgent is a non-root, privacy-first personal AI operator for Android (API 26+) built with Kotlin, Jetpack Compose, Material 3, Room, DataStore, WorkManager, AccessibilityService, NotificationListenerService, MediaProjection, and BYOK Google Gemini integration.

## Architecture Overview

### Nine Logical Agents
1. **Master Controller (`ORCH-01`)**: Bilingual NLU (English & Bengali / বাংলা), complexity routing, multi-agent coordination.
2. **Voice Agent (`VOX-02`)**: Custom wake word matching, local `AudioRecord` VAD, `SpeechRecognizer` (EN/BN), `TextToSpeech`, Headphone & Always-Listening modes.
3. **Phone Agent (`SYS-03`)**: Installed app launching, Accessibility navigation (Home/Back/Tap/Swipe/Scroll/Non-password text entry), volume, flashlight, brightness, Wi-Fi/Bluetooth settings, system screenshots.
4. **Vision Agent (`VIS-04`)**: Accessibility UI tree inspection, explicit-consent single-frame `MediaProjection` capture, zero-permission Photo Picker.
5. **App Agent (`APP-05`)**: Multi-app launch workflows, message draft intents (never silent sends), Storage Access Framework PDF/file finder.
6. **Web Agent (`WEB-06`)**: Web search, validated HTTPS public URL opening and HTML text extraction.
7. **Memory Agent (`MEM-07`)**: Room + DataStore persistence for preferences, contact nicknames, habits, and scheduled expiration cleanup.
8. **Task Agent (`TSK-08`)**: Step-by-step state machine (`PENDING`, `PLANNING`, `RUNNING`, `WAITING_FOR_PERMISSION`, `WAITING_FOR_CONFIRMATION`, `COMPLETED`, `FAILED`, `CANCELLED`), pause/resume/cancel.
9. **Security Agent (`SEC-09`)**: Strict JSON tool argument validation, SSRF/URL filtering, automatic OTP/password entry blocking, confirmation gates, audit logs, and global Emergency STOP.

## BYOK Gemini Configuration
- **No shared or hardcoded developer API key** is included in the APK.
- Enter your personal Gemini API key from Google AI Studio during the Setup Wizard or in **Gemini BYOK**.
- Default model: `gemini-3.6-flash` (free tier). Selectable: `gemini-3.8-flash`, `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite`. If a model is unavailable or rate limited the client automatically falls back through the free chain.
- Free key: https://aistudio.google.com/apikey (no billing). Type it in the app, or put `GEMINI_API_KEY=...` in `.env` for a personal build.
- Encrypted via **Android Keystore AES-256-GCM** and stored in app-private storage (`nexagent_gemini_vault.enc`).

## Completed vs Device/OS-Dependent Behavior
- **Completed in App**: Full 17-screen Compose UI, 13-stage Setup Wizard, 9-agent orchestration, 24+ schema-validated skills, BYOK Gemini REST client, AES-256-GCM Keystore vault, bilingual Local Intent Engine, Accessibility automation, Notification Listener with OTP redaction, Photo/Document Picker, Room + WorkManager persistence, and unit/Robolectric tests.
- **OS / OEM Dependencies**:
  - **Android 14+ Background Restrictions**: Microphone foreground services require `RECORD_AUDIO`, display a persistent notification with an immediate STOP button, and cannot auto-start silently after force-stop or reboot.
  - **Tecno HiOS / OEM Battery Optimization**: Allow NexAgent in Phone Master -> Auto-start & Battery Saver for reliable Always-Listening sessions.
  - **Google AICore (Gemini Nano)**: Detected dynamically; devices without AICore automatically use NexAgent's deterministic Local Intent Engine for offline commands.

## Build Instructions

### Prerequisites
- JDK 17+
- Gradle 9.3.1 (or run `gradle wrapper --gradle-version 9.3.1` once to generate `gradlew`)
- A `debug.keystore` in the project root (CI creates one automatically; locally: `keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"`)
- Android SDK Platform 36 (`compileSdk 36`, `minSdk 26`)

### Run Unit & Robolectric Tests
```bash
gradle :app:testDebugUnitTest
```

### Build Debug APK
```bash
gradle :app:assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

### Build Release APK
Set keystore environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) or configure signing:
```bash
gradle :app:assembleRelease
```
Output: `app/build/outputs/apk/release/app-release.apk`


## Background agent (v2)

- Open the app once after setup: it starts a foreground service (microphone), shows a draggable floating bubble and closes the screen. Tap bubble = talk, long-press = open app, notification has TALK / STOP.
- Hands-free loop: wake phrase -> command -> agent loop (plan, run, observe, re-plan up to 4 rounds) -> spoken reply -> follow-up turns without the wake word.
- Sensitive actions are confirmed by voice ("yes"/"no") when the app is not on screen; unanswered = denied after 60 s.
- Custom brain: persona + owner profile, long-term memory the model fills itself, last 12 chat turns, live time/battery.
- Message auto-reply (Settings): Off / Ask / Automatic. Direct chats only, OTP/money messages skipped, 15 s cooldown and 6 replies/hour per contact, optional AI signature.
- New skills: call, SMS, contacts, alarm, timer, calendar, media keys, system actions, settings pages, YouTube, navigation, web lookup, device status, memory recall, notification reply, wait.
