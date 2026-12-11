package com.hermes.assistant

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test

internal class VyomFactoryMcpTaskCompletionStoreTest {
    @Test fun persistsSuccessfulTaskIdentityAndDeduplicatesOnlyTheSameRevision() {
        val prefs = MemoryPrefs()
        val store = VyomFactoryMcpTaskCompletionStore(prefs)
        val task = task()
        assertTrue(store.markCompleted(task, 2_000L))
        assertTrue(VyomFactoryMcpTaskCompletionStore(prefs).isCompleted(task))
        assertFalse(store.markCompleted(task, 3_000L))
        assertFalse(store.isCompleted(task.copy(updatedAt = "2026-12-11T12:00:00Z")))
        assertFalse(store.isCompleted(task.copy(metadata = task.metadata.copy(sourceId = "new-source"))))
    }

    @Test fun startedAttemptSurvivesCrashAndBlocksAutomaticReplayUntilMarkedComplete() {
        val prefs = MemoryPrefs()
        val store = VyomFactoryMcpTaskCompletionStore(prefs)
        val task = task(issue = 21)
        assertTrue(store.markStarted(task, 1_500L))
        assertTrue(VyomFactoryMcpTaskCompletionStore(prefs).isHandled(task))
        assertFalse(store.isCompleted(task))
        assertFalse(store.markStarted(task, 1_600L))
        assertTrue(store.markCompleted(task, 2_000L))
        assertTrue(VyomFactoryMcpTaskCompletionStore(prefs).isCompleted(task))
        assertFalse(store.markStarted(task, 2_100L))
        assertFalse(store.markCompleted(task, 2_200L))
    }

    @Test fun completionForOneIssueDoesNotSuppressAnotherIssue() {
        val store = VyomFactoryMcpTaskCompletionStore(MemoryPrefs())
        assertTrue(store.markCompleted(task(issue = 11), 2_000L))
        assertFalse(store.isCompleted(task(issue = 12)))
    }

    @Test fun unreadableCompletionJournalFailsClosed() {
        val prefs = MemoryPrefs()
        prefs.edit().putString("completed_mcp_tasks_v1", "{broken").commit()
        assertThrows(IllegalStateException::class.java) {
            VyomFactoryMcpTaskCompletionStore(prefs).isCompleted(task())
        }
    }

    private fun task(
        issue: Int = 10,
        updatedAt: String = "2026-12-11T10:00:00Z"
    ): VyomFactoryGitHubClient.Task {
        val metadata = VyomFactoryStatus.Metadata(
            "P1", "in_progress", "chatgpt", "autopolis-$issue",
            VyomFactoryStatus.idempotencyKey("chatgpt", "autopolis-$issue")!!,
            emptyList(), VyomFactoryLaneRouter.Lane.CUSTOM, true
        )
        return VyomFactoryGitHubClient.Task(
            issue, "Implement Autopolis task", "Task body", "open",
            "https://github.com/riyas433554-dot/autopolis-royal-v3/issues/$issue",
            updatedAt, metadata, updatedAt
        )
    }

    private class MemoryPrefs : SharedPreferences {
        private val values = mutableMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
        override fun contains(key: String) = key in values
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
            override fun remove(key: String): SharedPreferences.Editor = apply { removals += key }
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
