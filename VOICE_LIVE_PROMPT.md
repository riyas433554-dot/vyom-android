# Prompt — GPT / Claude se poochhne ke liye (copy-paste ready)

> Neeche wala poora block copy karke ChatGPT ya Claude ko bhejo.

---

I am building an Android voice assistant app (Kotlin, single phone, owner speaks Hinglish — Roman Hindi mixed with English, e.g. "YouTube kholo aur trending videos dikhao"). ChatGPT Voice and Claude Voice feel instant and natural. My app does not. I need you to explain precisely how those systems work internally, and then give me a concrete implementation plan for Android/Kotlin under my constraints.

MY CURRENT SETUP
- Mic: Android AudioRecord, 16 kHz mono PCM16, source fallback VOICE_RECOGNITION → VOICE_COMMUNICATION → MIC. My own RMS VAD for the cloud path.
- STT options I have: (a) offline Vosk small-hi-0.22 / small-en-us-0.15 models via vosk-android, (b) ElevenLabs Scribe realtime WebSocket STT (needs API key), (c) Android SpeechRecognizer (not wired yet).
- TTS: offline Sherpa-ONNX + Piper voices (hi_IN pratham-medium, en_US lessac-medium). Roman Hinglish text is transliterated to Devanagari before the Hindi voice. Android TTS as fallback. ElevenLabs cloud TTS as another option.
- Brain: cloud LLM (NVIDIA NIM) streaming tokens. I play TTS sentence-by-sentence while tokens stream.
- Current bugs: (1) offline Vosk small model catches only ~2 of 10 words for Hinglish speech and garbles English words ("YouTube"); (2) replies sometimes never get spoken because the mic hears the speaker output (echo) and my barge-in logic cancels my own TTS; (3) my capture restarts too often, dropping the first words of each utterance; (4) I cannot tell when the user has finished speaking vs is just pausing mid-sentence.

PLEASE ANSWER THESE QUESTIONS CONCRETELY

1. HOW LIVE VOICE (ChatGPT Voice / Claude) WORKS INTERNALLY
- Full-duplex audio pipeline: frame size, streaming ASR (partial hypotheses every how many ms?), how partials are used.
- Turn-taking: exactly how does the system decide "user stopped talking, now I reply"? Cover VAD (Silero/WebRTC), silence duration thresholds, ASR endpointing probability, and semantic/prosody completeness (mid-thought pause vs finished sentence). How do they avoid cutting users off mid-sentence but still feel instant?
- While the assistant is SPEAKING: is the mic open? How does echo cancellation work (hardware AEC with playback reference signal)? How is barge-in detected (user talks over assistant) and how fast does TTS stop (~200ms)? How do they distinguish user speech from the assistant's own echo?
- Latency budget breakdown: speech-end → first audio out. Where do the milliseconds go, and what tricks (speculative generation, sentence chunking, streaming TTS) cut them?

2. MY ANDROID IMPLEMENTATION — STATE MACHINE
Give me a state machine (LISTENING / THINKING / SPEAKING / INTERRUPTED) in Kotlin-like pseudocode for this exact situation: AudioRecord input, one recognizer, one TTS player, cloud LLM streaming, NO guaranteed hardware AEC (VOICE_RECOGNITION source disables AEC on many phones). Specifically:
- When should mic frames feed the recognizer during TTS? Feed-silence? Gate completely? Buffer-and-resume?
- Barge-in rule that does not self-cancel on echo, using only: RMS energy, ASR partial text, and knowing exactly what text TTS is currently speaking.
- Endpointing parameters: trailing-silence ms to commit an utterance, min/max utterance length, how to handle a user who pauses 1-2s mid-sentence, false-commit protection.
- Capture lifecycle: what must NEVER restart mid-conversation (recognizer instance, AudioRecord) and why? How to keep first-words-of-utterance from being dropped?

3. STT ENGINE CHOICE FOR HINGLISH ON ANDROID
Owner speaks Roman-script Hinglish with English app/thing names. Compare for accuracy on code-switched Hinglish, latency, offline/online, cost, Android integration effort:
- Android SpeechRecognizer with Locale("hi","IN") / "en-IN" (Google speech services)
- Vosk larger Hindi models (vosk-model-hi-0.42 etc.) vs small
- whisper.cpp small/base on-device
- ElevenLabs Scribe realtime (cloud)
Recommend ONE primary + ONE fallback for (a) online and (b) fully offline. What language setting maximizes Hinglish accuracy? Should transcripts be post-processed Roman↔Devanagari, and where?

4. AUDIO FRONT-END
- Gain normalization: target peak/RMS before ASR, AGC on/off, when NS/AEC hurt ASR. Software gain formula for PCM16 frames.
- How to present mic level + live partial captions to the user as diagnostics.

5. TTS PIPELINE
- Sentence chunking rules for streaming LLM output (minimum chunk, punctuation), first-audio latency with an offline Piper-style engine, queue flushing on barge-in, and how to guarantee the reply is actually spoken (failure surfacing, not silent fallback).

6. DELIVERABLES I WANT FROM YOU
- The explanation (short, precise, no marketing fluff).
- Kotlin pseudocode for: endpointing decision, barge-in guard, and the conversation state machine.
- A parameter table (silence ms, min words, gain target, holdoff after TTS, etc.) with a one-line reason for each value.
- A 10-sentence Hinglish test script I can use to measure word accuracy before/after.

Assume: Kotlin + Android, no root, mid-range phone, owner is Hindi-dominant Hinglish speaker, app must also work offline for basic commands but cloud is usually available.
