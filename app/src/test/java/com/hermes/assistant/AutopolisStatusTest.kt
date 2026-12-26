package com.hermes.assistant

import org.junit.Assert.assertTrue
import org.junit.Test

class AutopolisStatusTest {

    @Test fun countsClassifyAndListActiveTitles() {
        val text = AutopolisStatus.summarize(
            listOf(
                AutopolisStatus.TaskRow("City road grid plan", "running"),
                AutopolisStatus.TaskRow("Video episode render", "queued"),
                AutopolisStatus.TaskRow("Logo pack", "completed"),
                AutopolisStatus.TaskRow("Old broken build", "failed")
            ),
            emptyList(),
            null
        )
        assertTrue(text.contains("4 total"))
        assertTrue(text.contains("2 chal/queue me"))
        assertTrue(text.contains("1 done"))
        assertTrue(text.contains("1 failed"))
        assertTrue(text.contains("City road grid plan"))
    }

    @Test fun emptyQueueSaysSoHonestly() {
        val text = AutopolisStatus.summarize(emptyList(), emptyList(), "Factory token nahi hai.")
        assertTrue(text.contains("koi local task queue me nahi"))
        assertTrue(text.contains("Factory note:"))
    }

    @Test fun factoryRowsAreListedWithNumbers() {
        val text = AutopolisStatus.summarize(
            emptyList(),
            listOf(AutopolisStatus.FactoryRow(7, "Render crash fix", "open", "high")),
            null
        )
        assertTrue(text.contains("#7"))
        assertTrue(text.contains("Render crash fix"))
        assertTrue(text.contains("Factory complaints held: 1"))
    }
}
