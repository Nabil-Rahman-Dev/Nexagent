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
