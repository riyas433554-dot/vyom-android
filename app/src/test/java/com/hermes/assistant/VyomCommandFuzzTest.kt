package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VyomCommandFuzzTest {
    private val apps = listOf("YouTube", "WhatsApp", "Instagram", "Chrome", "Gmail", "Maps")

    @Test fun misheardYoutubeIsCorrected() {
        assertEquals("YouTube", VyomCommandFuzz.bestMatch("youbute", apps))
        assertEquals("YouTube", VyomCommandFuzz.bestMatch("yotube", apps))
    }

    @Test fun correctWordsPassThrough() {
        assertNull(VyomCommandFuzz.bestMatch("youtube", apps))
        assertNull(VyomCommandFuzz.bestMatch("hello", apps))
        assertNull(VyomCommandFuzz.bestMatch("open", apps))
    }

    @Test fun shortOrFarWordsAreNeverReplaced() {
        assertNull(VyomCommandFuzz.bestMatch("ok", apps))
        assertNull(VyomCommandFuzz.bestMatch("bilkul", apps))
    }
}
