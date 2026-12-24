# Phase 5 — Image-generation research (NO implementation; decision gate)

Status: **research only.** Nothing in this note has been implemented; any
build step needs the owner's GO after reading it.

## The stack's current NVIDIA surface

Vyom already talks to NVIDIA's OpenAI-compatible host with its stored key:

- `NvidiaBrain.ENDPOINT` = `https://integrate.api.nvidia.com/v1/chat/completions`
  (`NvidiaBrain.kt:212`), plus `/v1/models` (`MainActivity.kt:5535`),
  `NemotronLiveClient.kt:45`, `SelfModificationClient.kt:184`.
- Auth = `Authorization: Bearer <nvidia key>` from phone prefs (same key the
  brain uses; `nvidia_api_key` in secure voice prefs).

## Finding 1 — image models are NOT on that host

`integrate.api.nvidia.com/v1/models` lists chat/vision/embedding models only.
Image (and video/audio) generation lives on a **second host, same key**:

```
POST https://ai.api.nvidia.com/v1/genai/<vendor>/<model>
Authorization: Bearer nvapi-...
```

- Model id goes in the **URL path**, not the body; this host has no `/models`
  list (GET → 404/405), so the model list must be maintained in code.
- Native `HttpURLConnection` code (what the app uses) reaches it with no new
  permission — plain HTTPS, `INTERNET` already declared.

## Finding 2 — catalog (hosted, from NVIDIA NIM API reference)

| Model | Path under `/v1/genai/` | Family notes |
|---|---|---|
| FLUX.1-dev | `black-forest-labs/flux.1-dev` | body: prompt, width, height, steps, cfg_scale, seed; docs list 768–1344 but state **only 1024 supported**; response `{artifacts:[{base64 JPEG, finishReason, seed}]}` |
| FLUX.1-schnell | `black-forest-labs/flux.1-schnell` | 1–4 steps, cfg_scale 0 |
| FLUX.1-Kontext-dev | `black-forest-labs/flux.1-kontext-dev` | image **edit** |
| FLUX.2-klein-4b | `black-forest-labs/flux.2-klein-4b` | newer klein family |
| FLUX-3-image-klein | `black-forest-labs/flux-3-image-klein` | 512–1568 px, step 16, W×H ≤ 1,062,400; `samples` **must be 1**; steps 1–50 (default 50); cfg default 3.5; response `{artifacts:[{base64 JPEG}]}` |
| SD 3 medium / 3.5 large/turbo/medium | `stabilityai/stable-diffusion-3[-medium|-3-5-…]` | body: prompt, negative_prompt, aspect_ratio, steps, cfg_scale, seed; response `{image: base64, finish_reason, seed}` |
| SDXL | `stabilityai/stable-diffusion-xl` | `text_prompts` array shape (differs from SD3/FLUX) |
| Stable Video Diffusion | `stabilityai/stable-video-diffusion` | image→video only, `{video: base64 mp4}` |

Not hosted (probed 404): Riva TTS/ASR — those are self-hosted NIMs only.

## Finding 3 — same key, trial terms, unverified live

- One `nvapi-` key works for both hosts (build.nvidia.com → API Keys).
- NVIDIA API **Trial Terms** apply: rate/usage limits before recommending to
  users — read them at build.nvidia.com before any implementation.
- **Not verified in this research:** real generation, latency, and the
  FLUX "1024-only" claim — needs one on-device (or keyed) smoke call. The
  sandbox has no NVIDIA key and no route to `ai.api.nvidia.com`, so no live
  probe was possible here; this is stated honestly, not assumed.

## Decision options (for the owner, after the smoke call)

1. **Hosted genai route (recommended first look):** new client against
   `ai.api.nvidia.com/v1/genai/...` reusing the existing stored key; response
   shapes differ per family → one small parser per family; deliver via the
   existing M6 `VyomFileCard` (SAVE/SHARE) — no new permission, no new host
   allowlist, no workflow/gradle changes.
2. **Self-hosted NIM:** needs a GPU box + container — out of scope for the
   phone; not recommended now.
3. **Do nothing:** keep image generation out of Vyom (chat stays text/vision).

Cost/limit unknowns to confirm with the owner before building: trial rate
limits, per-image billing after trial, and content-policy behaviour.

## Haru-4B (repeated for the file: research note only)

Full-duplex speech-to-speech, not TTS, no Hindi, ~12 GB GPU, community GGUF
~10.56 GB with known failure modes — unrelated to image generation; listed
here only so the Phase-4/5 notes stay in one place.
