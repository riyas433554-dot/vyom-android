# V1 — Offline Hindi TTS for Vyom (sherpa-onnx, zero app change)

Status: **documented enablement path — no app code changed.**
Owner does the phone-side steps below; Vyom keeps using the standard Android
TTS client it already has.

## Why zero app change works

Vyom speaks through the platform `android.speech.tts.TextToSpeech` API, not a
bundled engine:

- engine instance created in `MainActivity.kt:1521` (`TextToSpeech(this) { … }`)
- speak path: `speakReply` → `voiceProvider()` (`MainActivity.kt:5225-5231`) →
  `AndroidTtsProvider.speak` (`TtsProvider.kt:23-44`)
- provider chain: **ElevenLabs (if key set) → Android system TTS fallback**
  (`voiceProvider()`, `MainActivity.kt`); with no ElevenLabs key, every reply
  goes through the system engine.

Because the app is a plain system-TTS client, swapping the **phone's preferred
TTS engine** changes Vyom's voice with zero app edits.

## What to install (owner, on the phone)

1. Confirm ABI: most recent phones = **arm64-v8a**
   (Settings → About phone, or `adb shell getprop ro.product.cpu.abi`).
2. Download the Hindi engine APK from the official k2-fsa list
   (<https://k2-fsa.github.io/sherpa/onnx/tts/apk-engine.html>, releases at
   `github.com/k2-fsa/sherpa-onnx/releases`):
   - naming rule: `sherpa-onnx-{version}-{arch}-{lang}-tts-engine-{model}.apk`
   - Hindi pick (v2.0.3, model baked into the APK):
     **`sherpa-onnx-2.0.3-arm64-v8a-hin-tts-engine-vits-piper-hi_IN-pratham-medium.apk`**
   - model inside: `vits-piper-hi_IN-pratham-medium` (piper hi_IN, medium,
     22.05 kHz, single voice; standalone model tarball also exists at
     `releases/download/tts-models/vits-piper-hi_IN-pratham-medium.tar.bz2`)
3. Install the APK (Files → tap → allow install from that source).
4. Settings → System → Languages & input → **Text-to-speech output** →
   **Preferred engine** → select **"TTS Engine"** (the sherpa-onnx engine).
   This is a system-wide switch (AOSP has no per-app engine picker) — other
   apps using TTS switch too.
5. Rollback anytime: same screen → switch preferred engine back.

Optional alternative (multi-model engine, third-party fork):
`github.com/jing332/SherpaOnnxTtsEngineAndroid` — supports importing
`*.tar.bz2` model packs. Treat as community software; verify what it downloads
before importing packs.

## Verify inside Vyom

1. Profile → voice settings: the status line shows the active provider
   (`"Android TTS fallback"` when no ElevenLabs key — `TtsProvider.kt:45`).
2. Enable voice replies, send a Hinglish message, listen to the reply:
   Hindi words (e.g. "kya haal hai", "theek hai") must be pronounced as
   Hindi, not read letter-by-letter in English.
3. Offline check: airplane mode → reply still speaks (proves the engine runs
   locally, no network).

## Honest limitations (read before calling this done)

- **Locale pin:** Vyom sets the TTS locale to `en-IN` at init
  (`MainActivity.kt:1523`) and before every speak (`TtsProvider.kt:36`).
  The sherpa Hindi APK ships one voice; engines usually fall back to their
  default voice when the requested locale is missing — **this must be verified
  on device** (step 2 above). If Hindi output comes out English-voiced, the
  one-line locale handling becomes a flagged app follow-up (it is NOT part of
  this zero-change deliverable and will be reported before any edit).
- The provider chain prefers ElevenLabs when a key is configured — set no key
  (or clear it) to force the local engine.
- Quality/latency: piper medium, 22.05 kHz, sentence-chunked playback
  (`TtsProvider.kt:36-37` chunks at ~700 chars) — good assistant voice, not
  studio narration. First reply after engine switch may load the model once.
- Licenses: sherpa-onnx code is Apache-2.0; **model licenses vary** — check
  the license note on the model page before redistributing anything.
- No in-app voice picker for this engine (zero change): switching engines or
  voices happens in system settings only.

## Haru-4B research note (per brief: research only, not a candidate)

Haru-4B is a full-duplex speech-to-speech model, **not a TTS engine**: no
Hindi support, ~12 GB GPU requirement, community GGUF (~10.56 GB) with known
failure modes. It does not fit the V1 (zero-change) or V2 (in-app provider)
slots; revisit only if a future phase wants full-duplex voice and has GPU
budget.
