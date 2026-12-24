# VYOM — RESEARCH SHEET (copy-paste ready)
_Date: 2026-12-25 · Branch: arena/c91bdc81-vyom-android · Owner asks: restrictions, models, creators, roadmap_

---

## 1. AAJ KI PROBLEMS (status ke saath)

| # | Problem (owner screenshots se) | Status |
|---|---|---|
| P1 | Image attach → `Failed requirement.` | **FIXED (I1/I2)** — CI green `3808c63c`, **released NHI** (vC19 pending owner "Release") |
| P2 | Voice garbage / shouting tak bolna padta | **FIXED in vC18** (VAD floor 180ms/2.1×, Hindi Vosk 42MB, script voice) — device par install pending |
| P3 | "Samim approved hai phir Vyom bolta contact nahi dekh sakta" | **IDENTIFIED** — brain ko prompt me approved-list nahi jaati; tool execution time resolve hota hai. Vyom ne tool try hi nahi kiya. **Fix = prompt line** (batch J, parked) |
| P4 | "Orb overlay setting" koi dikhti nahi | **VYOM GALAT BOLA** — setting row exist hi nahi karti. Asli control: **Drawer → Control panel → ORB OVERLAY button** (grant maangega → floating orb on). Row add karna = batch J |
| P5 | NVIDIA vision restricted (404 Function not found) | Account-tier limit → **I2 fallback** likha (SUPER → meta/llama-3.3-70b) + provider switch = real fix |
| P6 | Vyom apne aap ko control nahi kar sakta (self-controls) | **FEATURE REQUEST CONFIRMED** = batch J (`vyom_config` tool: voice se apne prefs badle) — parked, owner GO pending |

---

## 2. RESTRICTIONS — SACH (grep-verified, guess nahi)

Restriction 3 alag jagah se aati hai — **ek hi jagah nahi hai**:

| Restriction | Asli source | Legitimate fix |
|---|---|---|
| **Vision blocked** | NVIDIA **account tier** (model API me nahi milta = HTTP 404) | (a) I2 fallback already written; (b) other provider (OpenAI/Anthropic/local VL); (c) local vision model |
| **RE / hacking refusals** | **NVIDIA model ka apna training refusal** — Vyom ka apna prompt (`VyomIdentityPolicy`) me koi "never reverse-engineer" line **NAHI hai** (poora file padha) | Different model chahiye — hosted frontier models sab apni safeguards rakhte hain; **no-refusal = local abliterated model** (section 4) |
| **Call/SMS gates** | **Hamara apna safety design** (owner-store, autonomy level, STOP CONTROL) — owner ke screenshots me likha "even at L3 confirmation" | **L3 autonomy = full power** (approved numbers auto-execute). Kill-switch hataunga NAHI — ye owner ki apni protection hai |

**Jailbreak/bypass repo for NVIDIA:** Content-filter jailbreak banana/copy karna = **main nahi karunga** (hosted service ke safeguards bypass = service agreement violation, aur mera line hai). Par **function-level limits** (vision 404, tool envelope) = wo "jailbreak" nahi, wo bugs/limits hain — **wo fix ho chuke hain (I1/I2) ya provider badalne se hal hote hain**. "Bilkul zero restriction" ka legal raasta = **section 4: local model**.

---

## 3. MODELS (owner ne choose karne ko kaha: Fable 5.2 + GPT-6.3 Astra)

**Dono VERIFIED REAL hain (search se, guess nahi):**

| | **Claude Fable 5.2** | **GPT-6.3 Astra** |
|---|---|---|
| Maker / release | Anthropic · 9 Nov 2026 | OpenAI · 11 Dec 2026 |
| API id | `claude-fable-5-2` | `gpt-6.3-astra` |
| Price (per 1M tok) | $8 in / $40 out | $8 in / $40 out (cached $0.40) |
| Context | 1M tokens | 1.05M tokens (128K out) |
| Speed | +30% vs 5.1; fast mode 2.5× | **Fastest frontier** (+25% serving vs 6.2) |
| Standout | Deep agentic work, 49.1% FrontierCode xhigh | Native **audio+video** understanding, persistent mode (ghanton tak kaam) |
| Cyber safeguards | **HAAN** — pen-test/exploit queries **block → Opus 4.8 par route** | Haan (standard) + "Respecting Warnings" me 29.3% misbehavior (system card) |

**Recommendation for Vyom brain (BrainPolicy me add):**
1. **Primary cloud brain = `gpt-6.3-astra`** — fastest, audio samajhta hai (voice ke liye), function-calling + MCP supported, same $8/$40.
2. **Deep-reasoning tier = `claude-fable-5-2`** — hardest planning/research tasks.
3. **Free default = NVIDIA Nemotron** (aaj ki tarah) — key na ho to chalta rahe.
4. **Honesty:** dono me **cyber safeguards inbuilt hain** — "zero refusal" chahiye to cloud nahi, **local model** chahiye (section 4).
5. **Owner action needed:** dono ke **paid API keys** apne account se doge tabhi integrate hoga (keys chat me mat bhejna — app settings me dalenge).

---

## 4. LOCAL / OPEN-SOURCE "NO RESTRICTION" MODEL (research, Dec 2026)

| Model (abliterated = refusal weights removed) | Size | Hardware | Note |
|---|---|---|---|
| **Qwen 3.8-27B Uncensored** (orcarouter GGUF, Aug 2026) | Q4_K_M 16.8GB | 24GB GPU / 32GB Mac | **Best overall** — coding + agents + vision (images/video native) |
| **Dolphin 3.0 Mistral 24B** | ~16GB | 16-24GB | Refusal-free finetune, function calling |
| **Hermes 4 (14B/36B/70B)** | 12GB+ | 12GB+ | Neutral alignment — system prompt se aap khud define karo behavior |
| **Gemma 4 26B-A4B uncensored** (MoE, ~4B active) | 12-16GB | 12-16GB | Sabse fast modest hardware par |
| huihui **Qwen 3.6-27B** abliterated | 16.8GB | 24GB | Proven classic, huge quant ecosystem |

**Key repos:**
- `huihui_ai` Ollama library — abliterated builds (Qwen3.6/3.8, GLM-4.6, qwen3-coder-next)
- **all-uncensored-ai** (MIT, 3.3k★) — one-command install, phone bhi support
- **Locally Uncensored** (AGPL, 5.7k★, v3.1.6 Dec 2026) — desktop studio + **Android APK**, phone pairing (LAN/QR), Ollama/llama.cpp backend
- Abraka: `github.com/PurpleDoubleD/locally-uncensored`

**Vyom integration path (proposal):** PC par Ollama chalao → Vyom ka `BrainPolicy` ek **OpenAI-compatible base URL** point kare (`http://<pc-ip>:11434/v1`) → phone sirf client. Phone par 27B chalna impossible hai (RAM) — **ye "dusre device control" wala pattern hi kaam aayega**.

---

## 5. CREATORS RESEARCH — Jarvis/Ultron/Maya/Nova wale kaise karte hain

### 5a. Zero-delay voice (common patterns — Vyom me apply ho sakte hain)
| Pattern | Koi kaise karta hai | Vyom relevance |
|---|---|---|
| **Native audio streaming** (STT→LLM→TTS roundtrip HATAO) | ULTRON + Jarvis-AI = **Gemini Live API** bidirectional audio, natural interruptions | Sabse bada latency lever — Vyom ka roundtrip abhi STT+LLM+TTS hai |
| **Fast-path pattern matching** (common command = LLM SKIP) | ankitjha67/JARVIS: "volume 50", "timer 5 min" = pattern se instant, LLM fallback only | Vyom me bhi: "samim ko call karo" → direct tool, LLM sirf ambiguity par |
| **Sub-second streamed TTS** | bertrandmbanwi/Jarvis: Kokoro TTS + chunked Opus streaming = sub-second | Vyom = Piper already streams? check + chunked playback |
| **Tuned VAD endpointing** | JARVIS_PAUSE=1.6-2.2s quiet-end, JARVIS_FOLLOWUP=12s bina wake-word sunna | Vyom ka VAD floor (vC18) isi direction me hai |
| **Tiered model routing** (fast model for quick, deep for hard) | bertrandmbanwi 3-tier; ankitjha67 "Best" router across 8 providers | BrainPolicy ka ULTRA/SUPER/fallback = same pattern (done) |
| **Wake word + push-to-talk + interrupt** | ULTRON echo-guard (apni awaaz khud na sun le) | Vyom N2 wake + overlay = partial |

### 5b. Dusre phone/laptop control (multi-device)
| Project | Kaise control karta hai |
|---|---|
| **ULTRON** (Mahbub0001, GitHub) | **Wi-Fi ADB** se Android phone: flashlight/WhatsApp/YouTube/volume/screenshot/battery — "Phone er flashlight on koro" · QR-pair remote dashboard · Gemini Live |
| **ezhilarjun/Jarvis** (Windows) | **ADB (cable/Wi-Fi)**: wake/unlock/tap/swipe/screenshot · device events bolkar sunata hai (charger, Wi-Fi, Bluetooth) |
| **ankitjha67/JARVIS** | **Mobile MCP** = iOS/Android real devices drive · LAN + **Tailscale** pairing (mobile data se bhi) · phone browser me "Desk" |
| **bertrandmbanwi/Jarvis** (Mac) | Multi-device audio routing (Mac+phone+tablet simultaneously), **Cloudflare Tunnel** = internet se remote mic |
| **aayushkaushik512/jarvis** | Browser-based: phone camera/screen share + laptop control, free Gemini key, Hinglish voice |

**Pattern:** PC = brain (Ollama/Cloud API) + **ADB/Tailscale/Tunnel** = phone/laptop endpoints + QR/8-digit pairing. Vyom ka reverse hoga (phone = brain ke paas) — par ADB + LAN pairing Vyom me bhi possible hai (Termux tools + LAN server).

### 5c. Named assistants — sach
- **ULTRON** = real GitHub projects (Gemini Live + ADB phone control + holographic avatar) ✅
- **Nova AI** = real (Vosk + pyttsx3, offline laptop assistant, low-latency focus) ✅ — Vyom ka Vosk stack isi family hai
- **Maya** = exact project verify nahi hua (multiple同名) — pattern same hai baaki sab se
- **Jarvis** = 5+ live repos mile (upar table) ✅

---

## 6. FUTURE ROADMAP (owner wishlist → honest mapping)

| Priority | Item | Kya chahiye | GO? |
|---|---|---|---|
| **R0** | **vC19 release** (image fix I1+I2) | owner: "Release" | ⏳ owner |
| **R1** | Install **vC18** (voice + wake fixes) | owner device | ⏳ owner |
| **R2** | Batch J: `vyom_config` self-control tool + Orb settings row + contact prompt fix | owner GO (pehle "no" tha, concept confirm kiya) | ⏳ owner |
| **R3** | **GPT-6.3 Astra / Fable 5.2** as brain tiers | Owner ke paid API keys (app settings me) | ⏳ owner keys |
| **R4** | **Fast-path commands** (call/SMS/timer = bina LLM) + latency audit | Code work — creator pattern apply | 🟢 ban sakta hai |
| **R5** | **Local model endpoint** (Ollama base-URL in BrainPolicy) | PC/Ollama owner ke paas | ⏳ owner hardware |
| **R6** | Multi-device: LAN pairing / ADB control (dusra phone-laptop) | Naya feature batch + permissions | 🟢 GO par |
| **R7** | Screen capture → vision ("Vyom screen dekhe") | Screenshot permission + batch | 🟢 GO par |
| **R8** | Home Assistant, Playwright browser, Telegram Bot API | Recipe items | 🟢 GO par |
| **R9** | WhatsApp/Instagram automation | ❌ ToS/ban risk — **nahi banunga** | 🔴 NO |
| **R10** | Active hacking tools | ❌ **nahi** — knowledge/chat = haan | 🔴 NO |

---

## 7. COPY-PASTE BLOCK (ek jagah sab)

```
VYOM STATUS — 2026-12-25
FIXED (released): vC18 = Hindi Vosk 42MB + VAD floor + script voice + background wake + overlay bubble.
FIXED (CI green, NOT released): image "Failed requirement" bug (envelope tolerance) + vision/model fallback (404/503/529 → SUPER → llama-3.3-70b). → "Release" bolo to vC19.
IDENTIFIED: "contact nahi dekh sakta" = brain ko approved-list prompt me nahi milti (tool fix = prompt line, batch J). "Orb setting" = Vyom ne galat bola; asli = Drawer→Control→ORB OVERLAY.
RESTRICTIONS: vision 404 = NVIDIA account tier (provider switch = fix); RE refusals = model ke andar (Vyom ke prompt me koi RE-ban NAHI); call/sms = apna safety design (L3 = full power, kill-switch rehta hai). Content-filter jailbreak = NO; legal no-refusal path = LOCAL abliterated model.
MODELS (verified): Claude Fable 5.2 (Anthropic, 9 Nov'26, $8/$40, 1M ctx, cyber-safeguard inbuilt) + GPT-6.3 Astra (OpenAI, 11 Dec'26, $8/$40, 1.05M ctx, fastest frontier, native audio/video). Rec: gpt-6.3-astra primary, fable-5-2 deep tier, NVIDIA free default. Dono paid keys maangte hain.
LOCAL ZERO-REFUSAL: Qwen 3.8-27B Uncensored (16.8GB Q4, 24GB GPU, vision+agents) · Dolphin 3.0 24B · Hermes 4 · Gemma 4 A4B. Ollama + OpenAI-compatible base URL se Vyom ka BrainPolicy point kar sakta hai (phone = client).
CREATORS (latency recipe): Gemini Live-style native audio streaming · fast-path pattern matching (common cmd = LLM skip) · Kokoro/edge chunked TTS sub-second · VAD 1.6-2.2s + follow-up 12s · tiered model routing · wake+PTT+echo guard.
CREATORS (multi-device): ULTRON = Wi-Fi ADB phone control + QR dashboard · ankitjha67/JARVIS = Mobile MCP + Tailscale · ezhilarjun/Jarvis = ADB tap/swipe/screenshot · bertrandmbanwi = multi-device audio + Cloudflare Tunnel.
HARD NO: WhatsApp/Instagram automation (ToS), active hacking tools. KNOWLEDGE: cybersecurity chat me haan.
NEXT FROM OWNER: "Release" (vC19) · vC18 install · Batch J GO · API keys (Astra/Fable) · GO items R6-R8.
```
