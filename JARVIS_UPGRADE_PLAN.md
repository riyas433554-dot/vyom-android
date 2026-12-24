# Vyom → Jarvis-grade assistant: research + phased plan (2026-12-13)

Owner directive: "pehle research karo dusre Jarvis/Ultron projects kaise bane, phir Vyom ko upgrade karo."
Research done (3 web searches, takeaways below), quick wins already shipped (F batch `c2122b2b`, CI GREEN),
bigger moves need owner GOs because they add NEW Android permissions.

## 1. How open-source Jarvis projects are built (findings)

| Pattern | Where seen | What it does |
|---|---|---|
| Wake word (openWakeWord / sherpa KWS) | achintya007-arch/JARVIS, joejoris/jarvis | Always-on "Hey Jarvis" ≈ 3 ms/frame, local, no cloud |
| Silero VAD endpointing | achintya007-arch/JARVIS | Decides when the owner stopped talking (silence ms) |
| Sustain-window + RMS false-trigger gates | Reezxy/Jarvis | Wake only if word sustained; RMS floor stops TTS bleed re-triggering |
| Sentence-streamed TTS | all | Speak while the LLM still generates (shipped in F1) |
| Barge-in (mic live while speaking) | all | Owner talks over the reply → TTS stops (shipped in F1) |
| State machine IDLE→LISTENING→PROCESSING→SPEAKING→INTERRUPTED | achintya007-arch/JARVIS | One brain, explicit states (Vyom voiceStateMachine ≈ this) |
| Screenshot vision→action loop | Google Project Jarvis / Mariner | See screen → act → observe; verification loops for risky actions (Vyom screen vision exists) |
| Speaker voiceprint | BiswasNehaa/JARVIS | Only owner's voice is obeyed |

## 2. Voice-pipeline frameworks (Pipecat / LiveKit Agents)

- **Pipecat**: frame pipeline transport→STT→LLM→TTS, interruption frames have system priority, Smart Turn v3.
- **LiveKit Agents**: agent joins a room as a participant; 3 pipeline types (cascaded, turn-based realtime, full-duplex).
  Full-duplex models (Gemini Live / GPT-Live) talk and listen at once; adaptive interruptions tell backchannel "uh-huh"
  apart from real interrupts.
- **Phone calls**: LiveKit **SIP / Twilio** = the agent joins an outbound phone call as a room participant →
  this is the industry answer to "Vyom call pe baat kare" (N3 below).

## 3. Where Vyom already matches / gaps

Already ✅: tool-brain execution (C), sentence-streamed voice + barge-in (F1), live captions, screen vision,
Hindi local TTS (sherpa auto-fetch F3), vision fallback (E3), state machine basics.

Gaps → phases:

### Phase N2 — "all-time assistant" (always-on)
- sherpa-onnx **keyword spotting** model (fits the existing sherpa stack) for a local wake word.
- Requires **NEW permissions**: `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MICROPHONE` (FGS mic type) and a
  persistent notification; optional `BOOT_COMPLETED` receiver to survive reboots.
- Battery impact: always-on KWS ≈ small (local, ~ms/frame), mic held continuously.
- **STOP-AND-ASK: needs owner GO (new Android permissions).**

### Phase N3 — "call pe baat kare" (talk during a placed call)
Android 10+ **blocks mic capture during a cellular (telecom) call** for normal apps — the current
telephony `placeCall` path can NEVER hear the other side. Honest options:

| Option | How | Cost |
|---|---|---|
| A. Self-managed ConnectionService | Vyom owns the call object (WhatsApp-style in-app call UI); our own call ⇒ our own audio routes | Large local build; new permission `MANAGE_OWN_CALLS` (+ maybe `MANAGE_OWN_CALLS` is normal-level) |
| B. SIP/VoIP bridge (LiveKit SIP / Twilio) | Vyom dials the SIP trunk, the AI joins the call as a participant, full-duplex audio over internet | Needs an account + keys (owner's), network dependent; new INTERNET-adjacent service but no blocked audio |
| C. Speakerphone hybrid | phone app on speaker, Vyom mic captures room audio | Works only in quiet rooms, echo/feedback, privacy-gray — not recommended |
| D. Defer | keep "places call + reports outcome" (current, G4 CONFIRM intact) | zero cost |

**Recommendation: B (LiveKit/Twilio SIP) for real in-call conversation; A if fully local/offline matters more.**

### Already shipped this round (F batch `c2122b2b`, CI 51510784389 GREEN)
- F1 live-feel voice: replies stream sentence-by-sentence to TTS while generating; barge-in cancels.
- F2 telecom: daily quotas unlimited + cooldown 0 (G4 new-number CONFIRM + STOP untouched).
- F3 Hindi Sherpa voice auto-prefetched at startup (+ button).
- F4 prompt: never mentions model routing/redirects.

## 4. Suggested order
1. F batch on device (owner test) → vC17 release when approved.
2. N2 always-on (GO needed) — smaller, self-contained.
3. N3 in-call (GO + architecture choice A/B) — largest.
4. Later polish: voiceprint, wake-word tuning gates, screenshot verify-loops hardening.
