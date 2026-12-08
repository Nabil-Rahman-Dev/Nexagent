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

# v1.6 - speed, hands-free, no confirmations

- Always listening (default ON): no wake word, the conversation stays open until you say "stop listening"; saying the
  wake word resumes it. Quick switch in Settings.
- "Ask before risky actions" is now OFF by default (switch in Settings): the agent does exactly what you say in one go.
  Passwords / OTP / card numbers remain blocked.
- Speed: follow-up AI rounds use the fastest model with minimal thinking; DB reads run in parallel and DB writes no longer
  block the first AI call; after opening an app it continues the moment the app is visible; screen-settle polling 100 ms.
- Home shows what the agent is doing (Listening / Working on it / Speaking).
- ARCHITECTURE.md added.

# v2.0

- Voice picker (Settings > Voice): six soft female Gemini voices, saved and used for EVERY spoken reply and for the
  pre-downloaded phrases. "Test voice" plays a sample and, if Gemini refuses, shows the exact reason (HTTP code and message).
- TTS robustness: each TTS model is tried with both request formats before moving on; errors are recorded.
- Home: "Recent" list of the last three tasks, haptic feedback on the mic, live status text.
- Version 2.0.0 (code 2).

# v2.1 - smooth voice

- One AudioTrack per reply: sentences are written into the same stream, so there are no gaps, restarts or clicks between them.
- 10 ms fade-in and 25 ms fade-out remove the pop at the start/end of speech.
- Text is sent as at most two pieces (a short first sentence for a fast start, then the rest as one piece) -> fewer seams.
- About one second of audio buffer, so a slow network chunk does not make playback stutter.

# v3.0 - modes, routines, self-built skills

- Tap the floating orb: menu with Talk/Pause, Normal mode, Task mode, Record a routine / Stop recording, Stop current task, Open app.
- Normal mode: fastest model, quick chat-like answers, still does what you ask. Task mode: deep planning, up to 40 rounds,
  keeps a "done so far" list so long jobs stay on track.
- Routines (Settings > Routines): record a task once by doing it, then Run, x10 or Loop. Recording only subscribes to
  taps/typing/scrolling while recording; passwords are never recorded. Voice/chat: Run my routine "name" 10 times / in a loop.
- Self-built skills: the AI can save any sequence of actions with create_macro and replay it with run_macro; saved routines
  are listed to the AI on every request. The persona rule forbids "I can't": it tries another way or says what is needed.
- Voice: only female voices. Cloud voice is retried once before falling back; the phone-voice fallback is pitched up so it
  never sounds male (Android cannot report a voice's gender). Sweeter, more tender speaking style.

# v3.1 - brain upgrades (first slice of the Ultimate plan)

- TaskClassifier (offline) + specialist role instructions (Research, Developer, Security, Vision, Automation).
- Model routing: Task mode and deep kinds use the selected strong model for the first plan; quick chat uses the fastest.
- BrainMetrics: latency and token usage of every cloud call (shown in Settings).
- Result verification in Task mode: before accepting "done" a quick check against the real screen; if the goal is not met,
  the loop continues (max 2 verifications).
- docs/ULTIMATE_PLAN.md: honest gap analysis against the master prompt.
