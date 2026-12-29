package com.hermes.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointDetectorTest {

    /** Frames khilao: speech start at t0, partials badalte hue, phir khamoshi. */
    private fun feed(d: EndpointDetector, from: Long, to: Long, speech: Boolean, partial: String): Boolean {
        var commit = false
        var t = from
        while (t <= to) {
            if (d.onFrame(t, speech, partial, false)) commit = true
            t += 100
        }
        return commit
    }

    @Test fun completeVerbCommitsAfter500msSilence() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo aur trending videos dikhao")
        // tail = "dikhao" (complete verb) -> 500ms khamoshi par commit (aakhri speech frame 900)
        assertFalse(feed(d, 1000, 1300, false, "YouTube kholo aur trending videos dikhao"))
        assertTrue(feed(d, 1400, 1500, false, "YouTube kholo aur trending videos dikhao"))
    }

    @Test fun incompleteEndingWaitsFull2000ms() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo aur")
        assertFalse("adhoora vakya 550ms/900ms pause par commit nahi hona chahiye", feed(d, 1000, 2800, false, "YouTube kholo aur"))
        assertTrue("2000ms khamoshi par pakka commit", feed(d, 2900, 3000, false, "YouTube kholo aur"))
    }

    @Test fun defaultTailWaits800ms() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "volume kam karo abhi")
        assertFalse(feed(d, 1000, 1600, false, "volume kam karo abhi"))
        assertTrue(feed(d, 1700, 1800, false, "volume kam karo abhi"))
    }

    @Test fun incompletePostpositionWaits() {
        val d = EndpointDetector()
        // "par" incomplete tail hai — user aksar yahan rukta hai ("WhatsApp par... Rahul ko bhejo")
        feed(d, 0, 900, true, "WhatsApp par")
        assertFalse(feed(d, 1000, 2400, false, "WhatsApp par"))
        assertTrue(feed(d, 2900, 3000, false, "WhatsApp par"))
    }

    @Test fun shortNoiseNeverCommits() {
        val d = EndpointDetector()
        feed(d, 0, 100, true, "hmm")
        assertFalse(feed(d, 200, 3000, false, "hmm"))
    }

    @Test fun unstablePartialDoesNotCommit() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "volume kam karo")
        // partial har frame badalta rahe -> textStable kabhi nahi, 900ms default par bhi commit nahi
        var commit = false
        var t = 1000L
        while (t <= 2400) {
            if (d.onFrame(t, false, "volume kam karo $t", false)) commit = true
            t += 100
        }
        assertFalse(commit)
    }

    @Test fun maxDurationForcesCommit() {
        val d = EndpointDetector()
        feed(d, 0, 14900, true, "kuch lamba sa vakya bol rahe hain")
        assertTrue(d.onFrame(15100, true, "kuch lamba sa vakya bol rahe hain", false))
    }

    @Test fun semanticCompletenessBasics() {
        assertTrue(EndpointDetector.isSemanticallyComplete("Bluetooth off kar do"))
        assertTrue(EndpointDetector.isSemanticallyComplete("YouTube kholo."))
        assertTrue(EndpointDetector.isSemanticallyComplete("message bhejna hai"))
        assertFalse(EndpointDetector.isSemanticallyComplete("YouTube kholo aur"))
        assertFalse(EndpointDetector.isSemanticallyComplete("message bhejna hai lekin"))
        assertFalse(EndpointDetector.isSemanticallyComplete("WhatsApp par"))
        assertFalse(EndpointDetector.isSemanticallyComplete(""))
        assertFalse(EndpointDetector.isSemanticallyComplete("   "))
    }

    @Test fun devanagariTails() {
        val d = EndpointDetector()
        // Devanagari incomplete tail "और" -> 2000ms wait
        feed(d, 0, 900, true, "YouTube खोलो और")
        assertFalse(feed(d, 1000, 2400, false, "YouTube खोलो और"))
        assertTrue(feed(d, 2900, 3000, false, "YouTube खोलो और"))
    }

    @Test fun resetClearsState() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "volume kam karo")
        d.reset()
        // reset ke baad bina speech ke koi commit nahi
        assertFalse(feed(d, 1000, 3000, false, "volume kam karo"))
    }

    @Test fun eagerCandidateAt300msForCompleteTailOnly() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo")
        d.onFrame(1100, false, "YouTube kholo", false)
        assertFalse("200ms khamoshi par eager nahi", d.eagerCandidate)
        d.onFrame(1200, false, "YouTube kholo", false)
        assertTrue("300ms khamoshi + stable + complete tail par eager pakka", d.eagerCandidate)

        val d2 = EndpointDetector()
        feed(d2, 0, 900, true, "YouTube kholo aur")
        d2.onFrame(1400, false, "YouTube kholo aur", false)
        assertFalse("adhoore tail par eager nahi (user soch raha hai)", d2.eagerCandidate)
    }

    @Test fun punctuationEndsCommitFast() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo.")
        // vakya bindu par khatam -> 350ms khamoshi par commit (aakhri speech 900)
        assertFalse(feed(d, 1000, 1200, false, "YouTube kholo."))
        assertTrue(feed(d, 1300, 1400, false, "YouTube kholo."))
    }

    @Test fun trailingCommaWaitsLikeIncomplete() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo, aur")
        // comma + incomplete tail -> 2000ms tak wait (sochne ka time)
        assertFalse(feed(d, 1000, 2800, false, "YouTube kholo, aur"))
        assertTrue(feed(d, 2900, 3000, false, "YouTube kholo, aur"))
    }
}
