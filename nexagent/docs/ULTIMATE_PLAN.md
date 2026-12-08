# NexAgent Ultimate - gap analysis and plan (against the master prompt)

Status words: DONE = in the code and unit-tested where possible; PARTIAL = exists but incomplete;
MISSING = not started. Nothing here has been build-verified by the author: the build runs only in CI.

| Module | Already in the app | Added in v3.1 | Missing |
|---|---|---|---|
| NexBrain | Hybrid local/cloud router, Gemini client with model fallback chain, per-model thinking control, BrainEngine persona + memory prompt, JSON tool plan, history trimming | TaskClassifier, specialist role prompts, model routing by task kind, BrainMetrics (latency/tokens), result verification (Task mode) | OpenAI/Claude/local providers, streaming, real context compression, native function-calling API |
| NexAgents | Agent roles in AgentRole, skills owned by roles, MasterOrchestrator loop (plan, act, observe, 40 rounds), cancellation, emergency stop | Specialist behaviour (Research, Developer, Security, Vision, Automation) as role instructions | Independent agent runtimes, per-agent budgets and permissions, agent-to-agent exchange |
| NexControl | ~40 skills: open app, tap/type/scroll, call, SMS, alarm, timer, media, ringer, flashlight, volume, settings pages, device status, navigation, clipboard | - | Storage analysis, file management, share-sheet integration, richer notification analysis |
| NexAuto | Agent loop, routines (record, run, x10, loop), self-saved routines (create_macro), task history | - | Scheduler (WorkManager), event triggers, checkpoints, templates, conditions |
| NexVoice | Wake word (phone recognizer), Gemini VAD + transcription, Gemini TTS (female voices), hands-free, Bangla + English | - | Offline wake-word model, true streaming STT, echo cancellation, barge-in (interrupting speech) |
| NexMemory | Room store of messages/facts/tasks, memory summary in the prompt | - | Embeddings + semantic search, encrypted database, export, episodic/project types |
| NexVision | Accessibility screen reading, optional screen capture to the cloud model | - | ML Kit OCR, QR, camera assistance, document analysis |
| NexDev | Developer specialist prompt only | prompt | Git/GitHub, API tester, diff preview, project indexing |
| NexCyber | Security specialist prompt only (defensive-only rule) | prompt | TLS/dependency/permission audit tools, report generation |
| NexInterface | Glass UI, orb, 3 tabs, routines, auto-reply, voice picker | Last-AI-call latency/tokens line in Settings | Live task timeline, agent dashboard polish, theme customization |

## Decisions that differ from the prompt (and why)
- Hilt, kotlinx.serialization and MockK are NOT introduced: the project uses a manual AppContainer, Moshi and JUnit.
  Migrating would rewrite working code (the prompt's own rules 3-5 and 18).
- "All sensitive operations require approval" conflicts with the owner's instruction "no confirmation". The existing switch
  (Settings > Ask before risky actions) is kept, default OFF. Credentials (password/OTP/card) stay blocked always.

## Suggested order
1. Build v3.1 in CI and fix whatever it reports.
2. NexMemory (embeddings + encryption) - improves every other module.
3. NexVision OCR (ML Kit) and NexAuto scheduler/triggers.
4. NexVoice barge-in; then NexDev / NexCyber tools.
