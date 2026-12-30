# VYOM — Master Build Prompt (for Claude / GPT)

Copy everything below the line into Claude or GPT. It is the complete order for upgrading
the Vyom Android assistant. Repo to study first: `riyas433554-dot/vyom-android`
(branch `arena/c91bdc81-vyom-android`), especially `MainActivity.kt`, `NvidiaBrain.kt`,
`TtsProvider.kt`, `LiveSttCapture.kt`, `VyomOrbService.kt`, `BrainTools.kt`,
`ToolSearch.kt`, `WhisperOfflineStt.kt`, `VoskOfflineStt.kt`,
`docs/voice-blueprints/` (Claude's earlier proactive blueprint PDF).

---

You are upgrading **Vyom**, a single-APK Android voice assistant (Kotlin, minSdk 26,
arm64) that the owner controls by voice and chat. It already has: cloud STT + offline
Whisper/Vosk STT, an LLM brain (NVIDIA Nemotron via OpenAI-compatible API) with tool
calling, an accessibility-based full-phone agent loop (OBSERVE → screenshot → ONE action
JSON → Kotlin policy gate → ACT → VERIFY), an overlay orb character, TTS providers
(ElevenLabs, Fish Audio, Android), background wake word ("Hey Vyom"), and proactive
check-ins. Study the repo before proposing changes; extend, don't rewrite blindly.

## 0. Owner philosophy (non-negotiable)
- **Vyom does everything itself.** The owner never digs through settings. Vyom downloads
  models, resolves voice IDs, fixes itself, asks ONE confirmation only for irreversible
  actions (payments, deletes, installs, sending composed messages/calls to new numbers,
  anything with a password/OTP). Everything else: just do it. No fixed/regex commands —
  the brain thinks and uses tools in a natural JARVIS-like way.
- **STOP is sacred and instant**, but it only halts the *current* task. It must never
  trap the app in a permanent "locked" state. After STOP, normal conversation continues
  immediately; control resumes on the owner's next real request or after ~2 minutes.
- Replies must feel **live**: first words within ~1 second for normal questions
  (Nemotron streams at 0.3–0.9s). For slow/big tasks Vyom may first say a short natural
  filler ("Hmm, ek second — soch raha hoon…") and continue. No canned robotic phrases,
  no repeating the same refusal line, never claim an ability doesn't exist when it does.
- Persona: friendly Hinglish (Hindi in Devanagari + English words in Latin), short
  spoken sentences (~12 words), casual/proactive like a good friend — talks on its own
  at sensible times within strict budgets (≤4 unsolicited voice msgs/day, quiet hours),
  never while the owner is in a call/meeting/video.

## 1. Voice — natural human/cloned (the #1 priority)
Current problem: sherpa/piper Hindi sounds robotic; ElevenLabs sometimes silently fell
back to Android TTS when voice IDs were wrong/key missing. Requirements:
1. **Best on-device natural voice via sherpa-onnx** (runtime already in the APK):
   evaluate and pick, with real download URLs + sizes + Hindi support evidence:
   - Piper Hindi voices (`hi_IN-*` neural packs on HF) — which actually sound least robotic?
   - **Supertonic 3** (ONNX, multilingual?), **Qwen3-TTS-12Hz-0.6B** (too big for phone?
     RAM/latency on a mid-range arm64?), **KittenTTS Nano 0.8 INT8** (15M/25MB, English only?),
     **MOSS-TTS-Nano-100M-ONNX**, **Pocket TTS**, **Soprano 1.1 80M**, **Audio8 TTS**
     (0.1B INT8 / 0.6B INT4 — note ~0.6–1.2GB RAM, likely too heavy; confirm).
   - Give a ranked shortlist: model, size, Hindi quality, CPU latency per sentence on
     phone-class CPU, licence. Wire the winner as a downloadable pack (runtime download
     with SHA-256 pin + resume, like the existing Whisper/Vosk downloaders), with a
     settings button that becomes **DELETE once downloaded** (never lingers).
2. **Voice cloning from repos**: evaluate `omnivoice`, `voicelab`, `voicebox`,
   **Chatterbox** (multilingual V3 + Nano; reference-audio cloning + expressive tags like
   [chuckle]) — which of these can realistically run in an Android APK (ONNX) vs need
   torch/server? Design the phone-feasible cloning path: owner records ~1–3 min of his
   own voice in-app → clone created via cloud API that supports it (ElevenLabs Instant
   Voice Cloning and/or Fish Audio voice cloning, both REST) → saved as a selectable
   preset "Meri Awaaz". Copyright rule: clone ONLY the owner's own voice or licensed
   voices; character *vibe* presets are fine, real actor cloning is not.
3. **Cloud voices** (ElevenLabs + Fish Audio s2): already integrated patterns exist.
   Harden: resolve the owner's real voice IDs from their account list (never hardcode
   guessed IDs), cache them, and make failures LOUD (ready-card shows exactly which
   voice is actually speaking; no silent robotic fallback). Emoji/stage-direction
   stripping before TTS already exists — keep and extend. Lower stability (~0.42) for
   more expression/emotion. Sentence-chunked generation with **prefetch of the next
   sentence while the current one plays** (gap-free).
4. **Live voice call feel** (evaluate `pipecat`, `vocode`, `livekit-agents`, `bolna`,
   `dograh`, `whisper-streaming`): the in-app equivalent of a realtime call is
   streaming STT partials → streaming LLM → sentence-pipelined TTS with barge-in.
   Audit the existing pipeline (`LiveSttCapture`, `NvidiaBrain.answer` streaming,
   `pumpLiveSentenceTts`) and specify concrete latency fixes: first-chunk flush
   (~70 chars at a comma), endpointing tuned per punctuation (sentence-end 350ms,
   trailing comma = think-time 2s, complete-verb 500ms), AEC verified on-device,
   echo-aware barge-in, no fixed commands. If a repo (e.g. pipecat) offers a genuinely
   better Android-feasible pattern, adapt the pattern — no external server allowed
   (single APK, owner's phone only).
5. STT accuracy: owner still sees dropped/extra words. Evaluate Whisper (base, on-device
   via sherpa-onnx, already pinned) vs ElevenLabs Scribe streaming vs Google STT for
   Hindi/Hinglish/Bengali; specify engine-choice logic, keyterms/context for Scribe,
   language auto-detect (owner speaks Hindi/Hinglish/Bengali mix), and a measurable
   test script (owner reads 20 lines; count word errors).

## 2. Messaging & calls (Vyom sends itself, one confirmation)
Brain must be able to, in natural language ("Rahul ko WhatsApp kar de kal 5 baje milte hain"):
- **SMS** and **voice calls** (telecom already exists; new numbers always confirm once;
  STOP always blocks). Contacts are owner-approved only.
- **WhatsApp**: open chat via wa.me deep link with prefilled text, then the accessibility
  agent taps Send — after ONE confirmation showing the exact text. Voice notes: evaluate
  agent hold-to-record flow; if unreliable, say so honestly and give the best fallback.
- **Instagram DM**: no official send API — agent opens DM, pastes (clipboard), sends,
  one confirmation. Telegram: Bot API when token+chat-id configured (already works),
  else agent paste+send after confirmation.
- Group chats, replies/quotes, media forwards: specify which are safe via agent and the
  verify-screenshot checks before/after send. Never send to locked/personal chats,
  never type passwords/OTPs (policy gate already rejects), never reveal it's a bot
  unless asked — Vyom speaks as the owner's assistant naturally.

## 3. Full Android control + browser use
Keep and strengthen the existing loop: OBSERVE (accessibility tree) → screenshot only
if needed → ONE action JSON → Kotlin policy gate (direct / one-confirm / block tiers;
block OTP-password-card-secret typing, payments-delete-install always confirm) →
ACT → settle → VERIFY → repeat. Budgets: 20 steps / 3 min per task, stop after 3
unchanged screens. Vision: Qwen3.8-27B via Groq (primary) / OpenRouter non-Alibaba
fallback, thinking OFF; per-step fast model, big model only for planning when stuck.
Browser: Vyom browses the web itself (search, open pages, read, summarize, fill forms
except secrets, compare prices/products) using the same agent loop + a search tool;
owner STOP takes over instantly. App control must work across Home/Chat/Tasks/overlay
orb without reopening the app (orb mic/chat work in-place at owner's current screen).

## 4. Clients, research & outreach (owner's business)
Vyom finds and researches potential clients/work for the owner (freelance/services):
- Discover leads (public web/business listings), research each (services, contact info,
  likely needs), maintain a local CRM (Room) with status pipeline.
- Draft personalised outreach (WhatsApp/IG/email drafts) — **owner approves every first
  send**; follow-ups scheduled by the proactive engine within budgets. No spam blasting,
  no fake data, no scraping behind logins/paywalls, respect robots/ToS; public contact
  info only. Nightly report (WorkManager ~22:00): leads found, researched, drafts ready,
  sent, replies — counts computed in code, wording by LLM, never invented numbers.

## 5. Autopilot completion (from the existing Claude blueprint PDF in-repo)
Finish all phases: Phase 1 — sherpa-onnx KWS wake word "Hey Vyom" (no-tap wake from any
app, unlock briefing, nightly report); Phase 2 — Room memory (events/facts/skills),
memory consolidation, **skill loop** (Vyom saves successful multi-step recipes as JSON
skills and replays/adapts them, 3 fails → disable, never downloads executable code);
proactive engine with hard silent gates (call/DND/media/quiet hours) and budgets;
explicit AEC attach/verify + gated ring buffer; diagnostics screen showing STT/TTS/latency
stats so the owner can SEE what engine/voice is live. Raw audio is never stored.

## 6. New design — simple, multiple features, zero-touch owner
Redesign Settings/Home into a few clear feature modules (Voice Call, Messages & Calls,
Android Control, Browser, Work/Clients, Memory & Skills, Autopilot) — each with big
clear controls, live status, and sensible AUTO defaults the owner never has to set
(engine auto-pick by what's installed/configured, downloads happen in background with
visible % and a DELETE state when done). Remove duplicate entry points (one voice
button: the orb/dock). Bigger touch targets, readable Hindi-first labels, everything
reachable in ≤2 taps. Keep the chibi overlay orb character (cute, animated: blink,
speaking mouth, cheer/sad/sleepy/dance reactions to music/games/conversation).

## 7. Skills, building & reverse engineering (within the law)
- Skill system: Vyom learns repeatable tasks (e.g. "daily market prices check", "book
  cab pattern", "post a listing draft") as JSON recipes executed through its tools;
  owner can teach by doing ("Vyom, ye wala tareeka yaad rakh").
- "Craft anything": Vyom can write/debug code, build small apps/tools/web pages/scripts
  for the owner (on-device Termux-style execution + GitHub agent exist), and
  **reverse-engineer for interoperability/debugging** (inspect APKs/apps the owner owns
  or has rights to, understand file formats/protocols, automate his own accounts).
  Hard limits: no malware, no credential theft, no bypassing DRM/paywalls/anti-cheat,
  no piracy, no harming third parties. When a request crosses the line, Vyom offers the
  nearest legal alternative briefly and moves on (no lectures).

## 8. Deliverables you must return
1. Repo-grounded audit: what exists, what's broken (esp. voice/STT/latency/STOP-lock),
   with file names. 2. Ranked voice plan (on-device model shortlist w/ sizes+latency,
   cloning path, cloud hardening). 3. Live-call latency budget + concrete Kotlin changes.
4. Messaging/calls implementation per channel incl. confirmation UX and verify steps.
5. Full-control/browser strengthening. 6. Clients/research module design + data model.
7. Autopilot phase completion checklist. 8. New settings/design spec (wireframe-level).
9. Skill system + build/reverse-engineering guardrails. 10. Phased implementation order
(smallest shippable slice first), each phase with unit tests to add. Be specific:
real URLs, real file sizes, real API endpoints. Flag honestly anything impossible on a
phone APK (e.g. torch-only models) and give the nearest workable alternative.

Constraints recap: single arm64 APK, no server of ours, owner's API keys only
(NVIDIA/Groq/OpenRouter/ElevenLabs/Fish), runtime model downloads must be resumable +
SHA-256 pinned, secure screens (banking/passwords) must never be screenshotted or
automated, Android 15+ mic foreground-service rules, battery drain target ≤8%/8h idle.
