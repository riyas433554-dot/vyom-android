package com.hermes.assistant

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomInboxStoreTest {
    @Test fun openRequestsAreDurableAndDuplicateBlockersAreDeduplicated() {
        val prefs = MemoryPrefs()
        val first = VyomInboxStore(prefs).add(draft(), nowMs = 1_000)
        val duplicate = VyomInboxStore(prefs).add(draft(), nowMs = 2_000)

        assertTrue(first.created)
        assertFalse(duplicate.created)
        assertEquals(first.request.id, duplicate.request.id)
        assertEquals(1, VyomInboxStore(prefs).open().size)
    }

    @Test fun setupInstructionsMayNameCredentialsButNeverStoreCredentialValues() {
        val prefs = MemoryPrefs()
        val accepted = VyomInboxStore(prefs).add(
            draft(details = "Add the GitHub token in Vyom secure settings, then retry."),
            nowMs = 1_000
        )
        assertTrue(accepted.created)
        assertThrows(IllegalArgumentException::class.java) {
            VyomInboxStore(prefs).add(
                draft(dedupeKey = "github-token-2", details = "Use this credential " + listOf("ghp", "123456789012345678901234567890123456").joinToString("_")),
                nowMs = 2_000
            )
        }
        assertFalse(prefs.getString("requests_v1", "").orEmpty().contains("ghp_"))
    }

    @Test fun resolveAndDismissAreOneWayAndDoNotChangeOtherRequests() {
        val store = VyomInboxStore(MemoryPrefs())
        val first = store.add(draft(), nowMs = 1_000).request
        val second = store.add(draft(dedupeKey = "repo-binding"), nowMs = 2_000).request

        assertTrue(store.resolve(first.id, nowMs = 3_000))
        assertFalse(store.resolve(first.id, nowMs = 4_000))
        assertTrue(store.dismiss(second.id, nowMs = 5_000))
        assertEquals(0, store.open().size)
        assertEquals(VyomInboxStore.Status.RESOLVED, store.all().first { it.id == first.id }.status)
        assertEquals(VyomInboxStore.Status.DISMISSED, store.all().first { it.id == second.id }.status)
    }

    @Test fun corruptedInboxFailsClosedWithoutOverwritingOriginalData() {
        val prefs = MemoryPrefs()
        prefs.edit().putString("requests_v1", "{broken").commit()
        val store = VyomInboxStore(prefs)

        assertThrows(IllegalStateException::class.java) { store.open() }
        assertEquals("{broken", prefs.getString("requests_v1", null))
    }

    @Test fun configKeyMustBeAnEnvironmentVariableName() {
        assertThrows(IllegalArgumentException::class.java) {
            VyomInboxStore(MemoryPrefs()).add(draft(configKey = "sk_live_" + "this_is_a_secret_value"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            VyomInboxStore(MemoryPrefs()).add(draft(configKey = "AKIA" + "1234567890123456"))
        }
        assertTrue(VyomInboxStore(MemoryPrefs()).add(draft(configKey = "AUTOPOLIS_GITHUB_TOKEN")).created)
    }

    private fun draft(
        dedupeKey: String = "github-token-required",
        details: String = "Add the GitHub token in Vyom secure settings, then retry.",
        configKey: String? = "GITHUB_TOKEN"
    ) = VyomInboxStore.Draft(
        category = VyomInboxStore.Category.SECRET,
        title = "GitHub access is required",
        details = details,
        destination = "Vyom → Profile → Secure credentials",
        source = "Autopolis mission",
        dedupeKey = dedupeKey,
        configKey = configKey
    )

    private class MemoryPrefs : SharedPreferences {
        private val values = mutableMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { updates[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = this
            override fun remove(key: String): SharedPreferences.Editor = apply { removals.add(key) }
            override fun clear(): SharedPreferences.Editor = this
            override fun commit(): Boolean {
                removals.forEach(values::remove)
                updates.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                return true
            }
            override fun apply() { commit() }
        }
    }
}
