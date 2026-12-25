# Vyom Redesign Research — "Vyom Aurora" (Batch M)

Owner directive (2026-12-13): study the wrapper assistants on the internet,
then redesign Vyom completely — old design's trace gone ("nam-o-nishan nahi"),
identity must feel like an ultimate superior AI assistant, matched to Vyom's
voice-first behavior, pop-up panels, and future updates.

## What the wrappers do well (studied 2026-12-13)

| Source | Pattern worth stealing | Source |
|---|---|---|
| ChatGPT Voice | The orb visual replaces the keyboard during voice; voice lives *inside* the chat, visual widgets inline in answers | aydesign.ai mobile AI design roundup |
| Gemini Live | Voice overlay is inline (does not hijack the screen); "Neural Expressive" fluid motion + haptics; screen share during voice | fast.io / krater.ai comparisons |
| Claude voice mode | Asks permission before using a connected tool (Gmail/Slack) — confirmation per capability, not per nag | krater.ai guide |
| Aria (OSS Android) | State-reactive accents: violet=idle, teal=listening, lavender=processing, amber=speaking; glass surfaces with hairline borders; single state machine drives UI | github.com/chartmann1590/aria-assistant |
| Mera AI (OSS Android) | Floating orb as its own service over any app; wake-word + sub-second *local* commands before any cloud call | github.com/creativenitish16-design/Mera-ai |
| Open Jarvis forks | "Your turn" / Allow cards: irreversible taps need the owner's finger; assistant stops at PIN/payment screens | github.com/mtlbkuchbhi47/open-jarvis, bilalhydercodes/Jarvis |
| Perplexity | The answer is a designed object with citations inline and source cards — not a raw chat bubble | aydesign.ai roundup |
| Pi | Voice-first, calm surface; responses read like spoken language | aydesign.ai roundup |

## Vyom Aurora identity (shipped Batch M)

Color theory applied:
- **Base — deep-space indigo ink `#05060F`**: Vyom means *sky*. Night-sky ink
  (bluer and deeper than the old graphite) gives OLED-friendly authority and
  lets every accent glow. Glass surfaces `#0C0F24` / cards `#111430` build
  the same indigo family upward.
- **Aurora teal `#2DD4BF` — listening / primary**: the aurora's active edge;
  complementary against the nebula violet, reads "awake and attending".
- **Nebula violet `#7C5CFF` — idle / thinking**: deep-space calm; the orb
  rests in violet, thinks in lavender `#A78BFA`.
- **Solar amber `#F59E0B` — speaking / needs-you**: warm, human, impossible
  to mistake for machine states. Used only when Vyom talks or wants a tap.
- **Magenta flare `#D946EF` — tasks in motion**: movement/energy reserved
  for running work, so a still screen never looks busy.
- **Signal rose `#FF5C7A` — errors/danger only**, emerald kept for verified
  success. Text `#EEF2FF` on `#9AA3C7` secondary (periwinkle gray from the
  same indigo family — no gray is ever neutral in Vyom).

Applied everywhere the old palette lived: `VyomDesignSpec`, `VyomTheme`,
`styles.xml` (status/nav/background), the GL orb particle sphere + halo +
energy arcs, the accessibility pop-up panel and its target markers, and the
hardcoded dialog surfaces. The word "Obsidian" is gone from code and tests.
Orb state semantics changed with the identity: READY=nebula, LISTENING=teal,
THINKING=lavender, SPEAKING=amber, TASK_RUNNING=magenta,
CONFIRM_NEEDED=amber (see VyomDesignSpecTest).

## Shipped in Batch M (this batch)

1. **Aurora redesign** across tokens, theme, window chrome, orb, panels.
2. **Client connectors**: call/SMS (existing telecom gates), WhatsApp
   draft-open via wa.me (owner taps Send), Telegram deep-link draft **or**
   real Bot-API send behind a confirmation dialog (owner's token, saved
   on-device in Connections), Instagram open + clipboard draft (no official
   DM API exists — stated honestly in-app). Natural speech routes via LLM
   tools; `/whatsapp`, `/telegram`, `/instagram` slash fast paths exist too.
3. **Connections screen** (Settings hub → SYSTEM → Connections): channel
   cards, Telegram token save, Home Assistant URL/token save + live
   `/api/` test, Autopolis pop-up demo.
4. **Pop-up report panel** over any screen (`showReportPanel` on the
   accessibility overlay): owner-tapped actions only.
5. **Autopolis status**: "autopolis ka kaam kitna hua" → local queue +
   Factory complaints summary; voice-asked also pops the panel.
6. **Deep research**: 5-angle planner (overview/latest/market/suppliers/
   risks) executed through the bounded WebReader into one cited report.
7. **Negotiation mandate policy**: proceed inside mandate; one rejected/
   countered term → owner confirmation; everything rejected → stop.
   (Policy engine; the conversation runner that drives live dealer chats
   is the next slice.)

## Honest next slices (not in this batch)

- Launcher icon refresh to Aurora (current PNG predates the redesign).
- Home Assistant *control* (switches/lights) behind confirmation dialogs —
  this batch ships link + status test only.
- Proactive scheduled reports (morning client digest) — panel exists,
  scheduler wiring next.
- Outreach conversation runner using OutreachNegotiationPolicy +
  connectors for live supplier talks (each external send confirmed inside
  the mandate rules).
- WhatsApp Business Platform (paid, verified API) as a separate opt-in for
  real auto-send — personal-number wa.me drafts remain the free path.
- Capability catalog entries for the new tools.
