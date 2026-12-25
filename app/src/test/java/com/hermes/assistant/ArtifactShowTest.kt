package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N: "agents ne kaisi video banayi, dikhao" - latest artifact picking. */
class ArtifactShowTest {

    private val tasks = listOf(
        "Autopolis episode render" to "Done renders/master.mp4 and https://files.example.com/mobile.mp4?x=1.",
        "Road grid design" to "https://files.example.com/road.png",
        "Logo pack final" to "zip at https://files.example.com/logo.zip, visit https://example.com/page)"
    )

    @Test fun extractLinksTrimsTrailingPunctuationAndDedupes() {
        val links = ArtifactShow.extractLinks(
            "a https://x.example.com/a.mp4. b https://x.example.com/a.mp4, c (https://x.example.com/b.png)"
        )
        assertEquals(listOf("https://x.example.com/a.mp4", "https://x.example.com/b.png"), links)
    }

    @Test fun kindOfClassifiesVideoImageFile() {
        assertEquals("video", ArtifactShow.kindOf("https://cdn.example.com/r/render.MP4"))
        assertEquals("video", ArtifactShow.kindOf("https://www.youtube.com/watch?v=abc"))
        assertEquals("image", ArtifactShow.kindOf("https://cdn.example.com/shot.png"))
        assertEquals("file", ArtifactShow.kindOf("https://cdn.example.com/report.pdf"))
    }

    @Test fun blankQueryPicksNewestArtifact() {
        val picked = ArtifactShow.pick(tasks, "")
        assertEquals("https://files.example.com/mobile.mp4?x=1", picked?.url)
        assertEquals("Autopolis episode render", picked?.title)
    }

    @Test fun videoQuerySkipsNewerNonVideoTasks() {
        val reordered = listOf(tasks[1], tasks[0])
        val picked = ArtifactShow.pick(reordered, "video")
        assertEquals("video", picked?.kind)
        assertEquals("Autopolis episode render", picked?.title)
    }

    @Test fun wordQueryMatchesTitleThenUrl() {
        assertEquals("image", ArtifactShow.pick(tasks, "road")?.kind)
        assertEquals("file", ArtifactShow.pick(tasks, "logo.zip")?.kind)
    }

    @Test fun noMatchReturnsNullHonestly() {
        assertNull(ArtifactShow.pick(emptyList(), ""))
        assertNull(ArtifactShow.pick(tasks, "nonexistentword"))
        assertNull(ArtifactShow.pick(listOf("T" to "no links here"), "video"))
    }

    @Test fun screenshotQueryMapsToImageKind() {
        val picked = ArtifactShow.pick(tasks, "screenshot")
        assertTrue(picked?.kind == "image")
    }
}
