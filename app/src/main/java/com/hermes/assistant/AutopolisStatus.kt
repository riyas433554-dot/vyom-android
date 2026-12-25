package com.hermes.assistant

/**
 * M: pure formatter behind "autopolis ka kaam kitna hua" answers.
 * MainActivity supplies rows (local task queue from [MainActivity]'s task
 * store + Vyom Factory complaints held on-device); this object only
 * classifies and formats. No Android, no network — fully unit-tested.
 */
internal object AutopolisStatus {

    data class TaskRow(val title: String, val status: String)

    data class FactoryRow(val number: Int, val title: String, val status: String, val priority: String)

    private val ACTIVE = setOf("queued", "pending", "running", "in_progress", "processing", "working")
    private val DONE = setOf("done", "success", "completed")
    private val FAILED = setOf("failed", "error", "cancelled", "canceled")

    fun summarize(tasks: List<TaskRow>, factory: List<FactoryRow>, factoryNote: String?): String {
        val active = tasks.filter { it.status.lowercase() in ACTIVE }
        val done = tasks.count { it.status.lowercase() in DONE }
        val failed = tasks.count { it.status.lowercase() in FAILED }
        val sb = StringBuilder()
        sb.append("Autopolis ka kaam:")
        if (tasks.isEmpty()) {
            sb.append("\n- Abhi koi local task queue me nahi hai.")
        } else {
            sb.append("\n- Local tasks: ${tasks.size} total - ${active.size} chal/queue me, $done done, $failed failed.")
            active.take(3).forEach {
                sb.append("\n  - chal raha: ${it.title.take(60)} (${it.status})")
            }
        }
        if (factory.isNotEmpty()) {
            sb.append("\n- Factory complaints held: ${factory.size}.")
            factory.take(3).forEach {
                sb.append("\n  - #${it.number} ${it.title.take(50)} · ${it.status} · ${it.priority}")
            }
        }
        factoryNote?.takeIf { it.isNotBlank() }?.let { sb.append("\n- Factory note: $it") }
        return sb.toString()
    }
}
