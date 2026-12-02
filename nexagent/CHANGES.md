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

# v1.3 - in-app agent

- Agent loop: up to 25 rounds. After every UI step the app waits for the screen to settle, re-reads it
  (60 visible items with labels, kind and coordinates) and asks the AI for the next step. A failed step no longer ends
  the task - the AI looks again and tries another way (stops after 3 failures in a row).
- Chained commands ("open YouTube and search ...") now go to the cloud agent instead of the offline parser.
- Accessibility: `click_by_text` matches text/description/hint/id with ranking and falls back to a gesture tap;
  `type_text` focuses the field, falls back to paste, and can submit (`submit=true`); new `press_enter` skill;
  scrolling targets the main list.
- Safety: clicking labels like Send/Pay/Buy/Delete/Post asks the user to confirm first; passwords/OTP stay blocked.
- Voice: command listening waits longer for the end of speech (1.8 s) so long commands are heard completely.
- Home shows "Turn on Accessibility" when the service is off (without it the app can only open apps).

# v1.4 - auto reply and conversation

- New Settings > Auto reply screen (it used to be buried in General). Modes: Off / Ask first / Auto.
- Auto mode now also texts SAVED contacts after a missed call (AI-written, 1 per contact per 30 min, needs SMS +
  Contacts permission) and, when the voice assistant is running and idle, tells you by voice who messaged/called and
  what it answered.
- Auto-reply no longer skips silently: no key, Local-Only mode, sensitive text etc. are written to the Security log.
- Voice conversation: spoken-style replies (1-3 sentences, no markdown/emoji), task confirmations in a full sentence,
  one clarifying question when unsure, up to 40 turns, tolerates one quiet round before ending.

# v1.5 - speed and accuracy

- LAG ROOT CAUSE: the Accessibility service walked the whole UI tree on every window-content event (many times a
  second in every app) and published it to nobody. It now does nothing on events; the screen is read only on demand.
  Event types reduced to window changes, timeout 300 ms.
- Listening: conversation turns now use our own recorder with adaptive voice-activity detection and Gemini
  transcription (Bangla, English and mixed). The phone recognizer remains the fallback and the wake-word listener.
  Wake word / names are passed as spelling hints.
- Speed: "Yes?" / "Okay." are pre-downloaded; UI settle checks every 150 ms (was 300 ms + longer waits).
- Actions: new `click_element(index)` taps exactly the numbered item the AI saw (works for unlabeled icons and
  duplicate labels); Send/Pay/Delete safeguards also apply to it.
- UI: aurora background is drawn once and moved by the GPU layer; Home no longer recomposes on every audio frame.
