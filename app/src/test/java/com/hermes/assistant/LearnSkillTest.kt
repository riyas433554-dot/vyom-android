package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnSkillTest {
    @Test fun fallbackFactsKeepSentenceLines() {
        val notes = listOf(
            "short",
            "Yeh ek bahut hi lambi aur saaf line hai jo memory me jaane layak hai bilkul sahi hai.",
            "https://example.com/some/very/long/url/that/should/not/be/kept/as/a/fact/at/all/here",
            "Dusri lambi line jo insaanon ke behavior ko samjhati hai aur kaafi upyogi hai sach me.",
            "tiny"
        ).joinToString("\n")
        val facts = LearnEngine.fallbackFacts("topic-x", notes)
        assertEquals(2, facts.size)
        assertTrue(facts.all { it.startsWith("(seekha: topic-x) ") })
    }

    @Test fun distillWithoutBrainFallsBack() {
        val notes = "Ek lambi saaf line jo facts me badal jayegi bina brain ke bhi aaram se yahan par likhi hai."
        val facts = LearnEngine.distill("topic-y", notes, null)
        assertEquals(1, facts.size)
        assertTrue(facts[0].contains("topic-y"))
    }

    @Test fun rotationCoversHumanTopics() {
        assertTrue(LearnEngine.ROTATION.size >= 8)
        assertTrue(LearnEngine.ROTATION.any { it.contains("Hinglish") || it.contains("trending") })
        assertTrue(LearnEngine.ROTATION.any { it.contains("YouTube") || it.contains("X Twitter") })
    }

    @Test fun skillStoreRoundtrip() {
        val items = listOf(
            SkillPlaybook("AC service", "window AC service dhundna", "STEP 1: search karo", 111L),
            SkillPlaybook("Passport renew", "passport renew karwana", "STEP 1: documents list", 222L)
        )
        val parsed = SkillStore.parse(SkillStore.serialize(items))
        assertEquals(2, parsed.size)
        assertEquals("AC service", parsed[0].name)
        assertEquals("STEP 1: search karo", parsed[0].steps)
        assertEquals(111L, parsed[0].createdAt)
    }

    @Test fun skillStoreParseSurvivesGarbage() {
        assertTrue(SkillStore.parse(null).isEmpty())
        assertTrue(SkillStore.parse("").isEmpty())
        assertTrue(SkillStore.parse("not json").isEmpty())
        assertTrue(SkillStore.parse("[{\"name\":\"\"}]").isEmpty())
    }

    @Test fun skillFindExactThenContains() {
        val items = listOf(
            SkillPlaybook("AC service dhundna", "g", "s", 1L),
            SkillPlaybook("Passport renew", "g", "s", 2L)
        )
        assertEquals("Passport renew", SkillStore.findIn(items, "passport renew")!!.name)
        assertEquals("AC service dhundna", SkillStore.findIn(items, "ac service")!!.name)
        assertNull(SkillStore.findIn(items, "xyz-not-there"))
        assertNull(SkillStore.findIn(items, "  "))
    }

    @Test fun parseFactLinesKeepsOnlyFacts() {
        val facts = LearnEngine.parseFactLines(
            "FACT: Pehli lambi fact line jo memory ke layak hai bilkul sahi tarike se likhi hai yahan.\n" +
                "BEHAVIOR: Dusri behavior line bhi kaafi lambi hai taaki filter pass ho jaye yahan par.\n" +
                "NONE\nrandom junk line",
            "test-tag"
        )
        assertEquals(2, facts.size)
        assertTrue(facts.all { it.startsWith("(seekha: test-tag) ") })
    }

    @Test fun personalityFactsSeededShape() {
        assertTrue(LearnEngine.PERSONALITY_FACTS.size >= 3)
        assertTrue(LearnEngine.PERSONALITY_FACTS.all { it.startsWith("(personality)") && it.length in 40..300 })
    }

    @Test fun conversationFactsWithoutBrainIsEmpty() {
        assertTrue(LearnEngine.extractConversationFacts("Owner: hi\nVyom: hello ji", null).isEmpty())
    }
}
