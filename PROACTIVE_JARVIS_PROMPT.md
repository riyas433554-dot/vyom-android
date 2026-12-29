# Prompt — GPT / Claude se PDF banwane ke liye (copy-paste ready)

> Neeche wala poora block copy karke ChatGPT ya Claude ko bhejo. Jaise pehle voice
> wala PDF banaya tha, waise hi iska bhi downloadable PDF blueprint maango.

---

Maine pehle tumse ek Android voice assistant (Vyom) ka live-voice architecture blueprint banwaya tha — wahi project hai. Ab dusra, bada sawal hai.

BACKGROUND
- Instagram par aajkal bahut log AI "wrapper" assistants bana kar post kar rahe hain — Ultron, Jarvis, Maya, Nova, Nexus jaise naam wale. Woh sirf command sunne ka wait nahi karte: khud se baat karte hain, casual chat karte hain, yaad rakhte hain, seekhte hain, peeche tasks chalate rahte hain, aur report dete hain.
- Mera Vyom abhi bilkul reactive hai: main kuch poochhu ya command du tabhi NVIDIA LLM ko request jaati hai, jawab aata hai, bas. Jab tak main na bolun, woh chup hai. Usme koi casual-conversation mode nahi, koi proactive behaviour nahi, koi all-time sochne/learn karne wala loop nahi.
- Owner ka kehna hai: "Jaise Jarvis hota hai — all time kisi na kisi kaam ko karna, execute karna, ya seekhna. Jab tak main na poochu tab tak khud se koi baat nahi karta, ye Vyom report kaise dega?"

ISKA DOWNLOADABLE PDF BLUEPRINT BANAO jo exact me bataaye:

1. PROACTIVE ASSISTANT ANDROID PAR ASAL ME KAISE BANTE HAIN
- Instagram wale wrappers ke peeche ka asal model samjhaO (ChatGPT/Claude/Gemini API + system prompt + TTS/STT, ya kuch aur?): kya woh sach me all-time sunte hain, ya sirf demo me aisa lagta hai? Android ke restrictions honestly batao — background mic (Android 12–15 foreground-service-mic rules, battery), wake-word engines (Porcupine, openWakeWord, Vosk keyword spotting), NotificationListenerService, Accessibility se context, WorkManager. Kya possible hai, kya marketing hai — saaf alag karo.

2. PROACTIVITY ENGINE DESIGN
- Vyom ko kab bolna chahiye, kab chup rehna chahiye — decision policy: time-of-day, calendar/reminders, pending tasks, notifications, charging state, foreground app, location rough (cell/wifi), usage patterns. Anti-annoyance rules: quiet hours, frequency cap (din me kitni baar khud bole), snooze/ignore learning ("ye bakwaas hai" bola to pattern seekho).
- Triggers ke examples: subah ki briefing (mausam + pending kaam + calendar), task follow-up ("kal wala kaam ho gaya?"), yaad dilana, khaali baithe par casual check-in. Har trigger ke liye: signal -> rule -> utterance style.

3. MEMORY AUR LEARNING LOOP
- Episodic memory: Vyom din bhar kya note kare (baat-cheet ke facts, pasand, kaam), on-device storage design, kab cloud LLM ko bhejna hai kab nahi.
- Nightly consolidation: roz raat ko din ka "report/diary" banana — kya include ho (hue kaam, seekhi cheezain, pending, galtiyan), kab aur kaise owner ko sunana/dikhana (voice briefing vs card).
- Skill learning: web/GitHub se seekhna safely (license check, test, sandbox) — humare paas LearnEngine jaisa kuch hai, usko is loop me kaise jodein.

4. TASK ENGINE
- Background me chalte kaam: reminders, follow-ups, price/news watch jaise safe examples. Queue, priority, retry, timeout, STOP/cancel hamesha owner ke haath me. Kaam fail ho to report me kaise dikhe.

5. CASUAL CONVERSATION DESIGN
- Formal Q&A wala Vyom casual dost wala kaise bane: persona prompt principles Hinglish (Hindi Devanagari + English Latin names), chhote spoken vakya, humor/halka mazaak, follow-up sawal, topic badalna, "bore ho raha hai" pehchan kar gaana/kahani/interesting baat offer karna. Examples do: owner khaali baitha hai -> Vyom kya bolega (Hinglish me 5-6 lines examples).

6. VOICE NATURALNESS (MERI AWAaz UT-PATANG HAI)
- Meri TTS offline Piper hai aur Devanagari conversion se uchharan bigadta hai. Options rank karo: LLM se seedha Devanagari+Latin likhwana, script-hisab se alag voices, ElevenLabs TTS, Android TTS, speed/prosody tuning. Kya best combo hai Hinglish ke liye, cost/latency trade-off ke saath.

7. SAFETY, PRIVACY AUR CONSENT
- All-time sunne ka matlab privacy risk: mic indicator, physical mute/STOP hamesha, "sunna band" mode, data on-device vs cloud boundary, bina-consent recording kabhi nahi, permission UX flows Android 14/15 ke hisab se.

8. KOTLIN IMPLEMENTATION BLUEPRINT (MERI SETUP KE HISAB SE)
- Meri existing setup: Android Kotlin app, NVIDIA NIM brain (streaming), Google/ElevenLabs STT, Sherpa-ONNX Piper TTS, floating orb overlay, Accessibility device-control tools, tasks + memory store, foreground wake service pehle se hai.
- Services/Components diagram: kaunsa service kya karega, event bus/state machine (IDLE/SLEEPING, LISTENING, THINKING, SPEAKING, PROACTIVE), WorkManager scheduling, rate limiter, queue flushing, battery saver rehne par kya band hoga.
- Pseudocode: proactivity decision function (signals -> bolna hai ya nahi), nightly report generation flow, idle check-in timer.

9. PHASED ROADMAP AUR ACCEPTANCE TESTS
- Phase 0 (abhi, chhota): contextual greeting, idle casual check-in, task-aware baatein.
- Phase 1: wake-word always-on sunna + briefing/report.
- Phase 2: full memory consolidation + skill learning loop.
- Har phase ke liye: effort, risk, device test script (10 test cases jaise pehle wale PDF me the), aur "done" ka matlab kya hai (measurements ke saath).

10. INSTAGRAM WRAPPERS SE KYA NAHI COPY KARNA
- Jhoothe claims, battery khaane wale hamesha-on loops, privacy traps, bina bataye recording — inko design me kaise avoid karein, honestly likho.

FORMAT
- Pehle wale PDF jaisa hi: downloadable PDF, Hinglish+English mix, tables, parameter starting values (facts bana kar mat likho — "start value, phone par tune karo" saaf likho), diagrams text me. Har claim ke saath ye batao ki woh verified hai ya recommendation.

Assume: Kotlin + Android, no root, mid-range phone, owner Hindi-dominant Hinglish/Bengali-mix speaker (West Bengal), cloud usually available, offline par basic kaam chalna chahiye, owner STOP hamesha control me rakhta hai.
