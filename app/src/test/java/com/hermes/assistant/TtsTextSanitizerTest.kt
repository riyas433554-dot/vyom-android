package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsTextSanitizerTest {

    @Test fun timeExpandsToHindiWords() {
        val out = TtsTextSanitizer.clean("मीटिंग 7:30 बजे है")
        assertTrue(out, out.contains("साढ़े सात"))
        assertFalse(out, out.contains("7:30"))
    }

    @Test fun quarterTimes() {
        assertTrue(TtsTextSanitizer.clean("समय 7:15 है").contains("सवा सात"))
        assertTrue(TtsTextSanitizer.clean("समय 7:45 है").contains("पौने आठ"))
        assertTrue(TtsTextSanitizer.clean("समय 9:00 है").contains("नौ बजे"))
        assertTrue(TtsTextSanitizer.clean("समय 7:20 है").contains("सात बजकर बीस मिनट"))
    }

    @Test fun percentAndRupeesExpand() {
        val out = TtsTextSanitizer.clean("कीमत ₹500 है, 15% छूट मिली")
        assertTrue(out, out.contains("पाँच सौ रुपये"))
        assertTrue(out, out.contains("पंद्रह प्रतिशत"))
        assertFalse(out, out.contains("%"))
        assertFalse(out, out.contains("₹"))
    }

    @Test fun plainNumbersExpandInDevanagariSentences() {
        assertTrue(TtsTextSanitizer.clean("मेरे पास 3 किताबें हैं").contains("तीन"))
        assertTrue(TtsTextSanitizer.clean("साल 2026 चल रहा है").contains("दो हज़ार छब्बीस"))
        assertTrue(TtsTextSanitizer.clean("245 लोग आए").contains("दो सौ पैंतालीस"))
    }

    @Test fun latinTextUntouched() {
        assertEquals("Meeting at 7:30 today, 15% off", TtsTextSanitizer.clean("Meeting at 7:30 today, 15% off"))
        assertEquals("Price is ₹500 now", TtsTextSanitizer.clean("Price is ₹500 now"))
    }

    @Test fun markdownStillStripped() {
        assertEquals("ठीक है YouTube खोल रहा हूँ", TtsTextSanitizer.clean("ठीक है **YouTube** खोल रहा हूँ"))
    }

    @Test fun emojiNeverReadAloud() {
        val out = TtsTextSanitizer.clean("वाह 😂 क्या बात है 🔥")
        assertFalse(out, out.contains("😂"))
        assertTrue(out, out.contains("वाह") && out.contains("क्या बात है"))
    }

    @Test fun emoticonsStripped() {
        val out = TtsTextSanitizer.clean("ठीक है :) YouTube खोल रहा हूँ XD")
        assertFalse(out, out.contains(":)"))
        assertTrue(out, out.contains("YouTube"))
    }

    @Test fun stageDirectionsRemovedContentKept() {
        assertEquals("वह बोला ठीक है", TtsTextSanitizer.clean("वह (हसते हुए) बोला ठीक है"))
        assertTrue(TtsTextSanitizer.clean("कीमत (500 रुपये) में है").contains("पाँच सौ रुपये"))
    }
}
