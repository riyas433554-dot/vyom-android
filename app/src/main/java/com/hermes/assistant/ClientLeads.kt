package com.hermes.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * X14 (Claude master plan §6/§9): clients pipeline + skills — local JSON stores
 * (Room baad me). Har research fact sourceUrl ke saath hi judta hai; bina source
 * ke fact draft me nahi jayega. Skills JSON recipes hain, kabhi executable code nahi.
 */
internal object ClientLeads {

    val STATUSES = listOf("DISCOVERED", "RESEARCHED", "DRAFTED", "APPROVED", "SENT", "REPLIED", "WON", "LOST", "DO_NOT_CONTACT")

    data class Lead(
        var id: String,
        var name: String,
        var business: String = "",
        var city: String = "",
        var status: String = "DISCOVERED",
        var score: Int = 0,
        var facts: MutableList<String> = mutableListOf(),
        var sourceUrl: String = ""
    )

    private fun file(ctx: Context) = File(ctx.filesDir, "vyom_leads.json")

    fun load(ctx: Context): MutableList<Lead> {
        val f = file(ctx)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<Lead>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val facts = mutableListOf<String>()
                val fa = o.optJSONArray("facts")
                if (fa != null) for (j in 0 until fa.length()) facts.add(fa.optString(j))
                out.add(
                    Lead(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        business = o.optString("business"),
                        city = o.optString("city"),
                        status = o.optString("status", "DISCOVERED"),
                        score = o.optInt("score", 0),
                        facts = facts,
                        sourceUrl = o.optString("sourceUrl")
                    )
                )
            }
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, leads: List<Lead>) {
        runCatching {
            val arr = JSONArray()
            for (l in leads) {
                val o = JSONObject()
                    .put("id", l.id).put("name", l.name).put("business", l.business)
                    .put("city", l.city).put("status", l.status).put("score", l.score)
                    .put("sourceUrl", l.sourceUrl)
                    .put("facts", JSONArray(l.facts))
                arr.put(o)
            }
            file(ctx).writeText(arr.toString())
        }
    }

    fun add(ctx: Context, name: String, business: String, city: String, sourceUrl: String = ""): Lead {
        val leads = load(ctx)
        val lead = Lead(
            id = "lead-" + System.currentTimeMillis().toString(36),
            name = name.trim(), business = business.trim(), city = city.trim(),
            sourceUrl = sourceUrl.trim()
        )
        leads.add(lead)
        save(ctx, leads)
        return lead
    }

    private fun find(leads: List<Lead>, idOrName: String): Lead? {
        val q = idOrName.trim().lowercase()
        return leads.firstOrNull { it.id.equals(q, true) || it.name.lowercase() == q }
            ?: leads.firstOrNull { it.name.lowercase().contains(q) }
    }

    fun setStatus(ctx: Context, idOrName: String, status: String): Boolean {
        if (status.uppercase() !in STATUSES) return false
        val leads = load(ctx)
        val lead = find(leads, idOrName) ?: return false
        lead.status = status.uppercase()
        save(ctx, leads)
        return true
    }

    /** Fact sirf sourceUrl ke saath judta hai (Claude §6: source nahi to draft me nahi). */
    fun addFact(ctx: Context, idOrName: String, fact: String, sourceUrl: String): Boolean {
        if (sourceUrl.isBlank() || fact.isBlank()) return false
        val leads = load(ctx)
        val lead = find(leads, idOrName) ?: return false
        lead.facts.add(fact.trim() + " (" + sourceUrl.trim() + ")")
        if (lead.sourceUrl.isBlank()) lead.sourceUrl = sourceUrl.trim()
        if (lead.status == "DISCOVERED") lead.status = "RESEARCHED"
        save(ctx, leads)
        return true
    }

    fun counts(ctx: Context): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        for (l in load(ctx)) out[l.status] = (out[l.status] ?: 0) + 1
        return out
    }
}

/** X14: skill loop — JSON recipes, allowed tools se hi chalenge, 3 fail par disable. */
internal object OwnerSkillStore {

    data class Skill(var name: String, var goal: String, var fails: Int = 0, var disabled: Boolean = false)

    private fun file(ctx: Context) = File(ctx.filesDir, "vyom_skills.json")

    fun load(ctx: Context): MutableList<Skill> {
        val f = file(ctx)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<Skill>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(Skill(o.optString("name"), o.optString("goal"), o.optInt("fails", 0), o.optBoolean("disabled", false)))
            }
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, skills: List<Skill>) {
        runCatching {
            val arr = JSONArray()
            for (s in skills) {
                arr.put(JSONObject().put("name", s.name).put("goal", s.goal).put("fails", s.fails).put("disabled", s.disabled))
            }
            file(ctx).writeText(arr.toString())
        }
    }

    fun teach(ctx: Context, name: String, goal: String): Skill {
        val skills = load(ctx)
        val existing = skills.firstOrNull { it.name.equals(name, true) }
        val skill = existing ?: Skill(name, goal).also { skills.add(it) }
        skill.goal = goal
        skill.fails = 0
        skill.disabled = false
        save(ctx, skills)
        return skill
    }

    fun find(ctx: Context, name: String): Skill? {
        val q = name.trim().lowercase()
        val skills = load(ctx)
        return skills.firstOrNull { it.name.equals(q, true) }
            ?: skills.firstOrNull { it.name.lowercase().contains(q) || q.contains(it.name.lowercase()) }
    }

    fun recordOutcome(ctx: Context, name: String, success: Boolean): Skill? {
        val skills = load(ctx)
        val skill = skills.firstOrNull { it.name.equals(name, true) } ?: return null
        if (!success) {
            skill.fails += 1
            if (skill.fails >= 3) skill.disabled = true
        } else {
            skill.fails = 0
        }
        save(ctx, skills)
        return skill
    }
}
