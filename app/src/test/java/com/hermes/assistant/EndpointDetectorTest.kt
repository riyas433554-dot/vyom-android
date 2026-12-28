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

    @Test fun completeSentenceCommitsAfter700msSilenceWhenStable() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo aur trending videos dikhao")
        // 700ms khamoshi tak wait — stable partial par 700ms par commit
        assertFalse(feed(d, 1000, 1500, false, "YouTube kholo aur trending videos dikhao"))
        assertTrue(feed(d, 1600, 1800, false, "YouTube kholo aur trending videos dikhao"))
    }

    @Test fun incompleteEndingWaitsFull1800ms() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "YouTube kholo aur")
        assertFalse("adhoora vakya 700ms pause par commit nahi hona chahiye", feed(d, 1000, 2600, false, "YouTube kholo aur"))
        assertTrue("1800ms khamoshi par pakka commit", feed(d, 2700, 2800, false, "YouTube kholo aur"))
    }

    @Test fun shortNoiseNeverCommits() {
        val d = EndpointDetector()
        feed(d, 0, 100, true, "hmm")
        assertFalse(feed(d, 200, 2000, false, "hmm"))
    }

    @Test fun unstablePartialDoesNotCommitEarly() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "volume kam karo")
        // partial badalta rahe -> stable count 1 hi rahega, 700ms par commit nahi
        var commit = false
        var t = 1000L
        while (t <= 1600) {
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
        assertFalse(EndpointDetector.isSemanticallyComplete("YouTube kholo aur"))
        assertFalse(EndpointDetector.isSemanticallyComplete("message bhejna hai lekin"))
        assertFalse(EndpointDetector.isSemanticallyComplete(""))
        assertFalse(EndpointDetector.isSemanticallyComplete("   "))
    }

    @Test fun resetClearsState() {
        val d = EndpointDetector()
        feed(d, 0, 900, true, "volume kam karo")
        d.reset()
        // reset ke baad bina speech ke koi commit nahi
        assertFalse(feed(d, 1000, 3000, false, "volume kam karo"))
    }
}
