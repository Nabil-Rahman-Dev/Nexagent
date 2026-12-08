# NexAgent architecture

```
 voice / chat / notification
            |
   Listening layer           VoiceListeningService (always-on, hands-free)
   - wake word (on-device)   GeminiSpeechListener (VAD + Gemini transcription), phone recognizer as fallback
            |
   MasterOrchestrator        one task per command: plan -> act -> observe -> repeat (max 25 rounds)
            |
   Brain / Router            HybridAiRouter: offline parser for simple commands, Gemini for everything else
   (ai/)                     BrainEngine: memory, persona, history
            |
   Skills (agents/)          typed tools: open_app, click_element, type_text, scroll, call, sms, alarm ...
            |
   Security                  SecurityPolicyValidator: blocks passwords/OTP/card data; optional confirmations
            |
   Automation (automation/)  AccessibilityBridge (read screen on demand, tap/type/scroll), PhoneActions, hardware
            |
   Voice out                 CloudVoicePlayer (Gemini TTS, sentence pipelining) -> phone TTS fallback
```

Rules of the loop
- Round 0 uses the selected model; follow-up rounds use the fastest model (they only choose the next step).
- After each UI step the app waits for the screen to settle, re-reads it (numbered list) and asks for the next step.
- A failed step never ends the task; three failures in a row do.
- Credentials (passwords, OTP, card numbers) are always blocked. "Ask before risky actions" is optional (off by default).

Modes and routines
- NORMAL: fast model, <= 8 rounds, conversational. TASK: selected model for the first plan, <= 40 rounds, progress notes.
- MacroRecorder (events while recording) -> MacroStore (macros.json) -> run_macro / create_macro skills -> same skill executor.
