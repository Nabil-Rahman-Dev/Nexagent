# NexAgent update (v1.1)

## Fixed: "No internet" shown while online
- `PermissionManager.checkInternetAvailable()` required `NET_CAPABILITY_VALIDATED`, which Android often does not set on
  mobile/ISP/private-DNS networks. It now only needs a network with internet capability.
- `HybridAiRouter` no longer blocks the cloud when that pre-check says offline: it always tries Gemini when a key exists
  and only falls back to the local engine on a real DNS/connect failure.
- Timeouts are no longer reported as "No Internet" (they say the connection is slow).

## Fixed: slow AI models
- Gemini 3.x defaulted to medium/high thinking. Requests now send `thinking_level = low` (2.5 Flash: budget 0), with a safe
  retry without it if a model rejects the setting.
- Models that return 404 are remembered for 30 min (no wasted round-trips), `gemini-flash-latest` added to the fallback chain.
- Faster timeouts, HTTP/2 + connection pool, TLS pre-warm at app start, shorter chat history (8 turns), output caps.

## New voice (sweet female)
- Gemini TTS (`gemini-3.8-flash-lite-tts` -> `3.8-flash-tts` -> `2.5-flash-tts`), voice "Sulafat" (warm female), Bengali supported.
- Long replies are split into sentences, fetched in parallel and played in order; short phrases are cached.
- Offline / no key / failures: falls back to the phone voice, now picking the best female voice with softer pitch.
- Change the voice in `CloudVoice.kt` (`DEFAULT_VOICE`: Achernar, Vindemiatrix, Leda, Aoede, Kore ...).

## Faster, more accurate listening
- Wake word checks ALL recognizer hypotheses (5), with the wake phrase passed as a recognition bias.
- Shorter end-of-speech windows (command sent ~0.5 s sooner), language preference hint.

## UI
- Animated aurora backdrop + frosted glass cards, glass top bar and bottom navigation, glass chat bubbles and composer
  (`ui/components/GlassKit.kt`).

# v1.2

- Package / applicationId is now `com.nabil.nexagnet` (sources moved, manifest and tests updated).
  Because the ID changed, Android installs it as a NEW app; uninstall the old build first.
- Navigation reduced to 3 tabs: Home, Chat, Settings. Every other screen is reached from the Settings list.
- Home: one mic button, a setup card only when something needs attention, six quick commands.
- Chat: only input, mic and send (screen-context chip appears only when allowed). Developer labels removed from bubbles.
- Emergency stop is a small icon (Home and Chat only).
- Offline command parser now understands: call, SMS, alarm, timer, media keys, play on YouTube, silent/vibrate/normal,
  navigate to, lock screen, battery/time - in English and Bangla (including Bangla digits).
- AI-Studio references removed from build files and comments.

# v1.2.1 (build fixes)

- Gradle: KSP plugin 2.3.5 -> 2.3.12 and google-services 4.5.0 -> 4.4.4 (the old versions do not exist on Maven).
- VoiceEngine: `RecognizerIntent.EXTRA_ADDITIONAL_LANGUAGES` is not in the SDK; the same extra is now passed by its
  string key. On-device recognizer is only used on API 33+ (`isOnDeviceRecognitionAvailable` needs 33).
- CI: new `.github/workflows/build.yml` (Gradle 9.3.1 pinned, SDK licenses, debug keystore, `.env.example` recreated
  if missing, error summary printed at the end of the log, signed release on tags).
- Added `.env.example` (placeholder key only).
