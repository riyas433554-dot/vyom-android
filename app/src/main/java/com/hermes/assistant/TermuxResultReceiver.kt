package com.hermes.assistant

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Only Termux receives the one-shot callback. No exported receiver or implicit mutable intent. */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.action ?: return
        val future = waiting.remove(id) ?: return
        val bundle = intent.getBundleExtra("result")
        if (bundle == null) future.completeExceptionally(IllegalStateException("Missing Termux result"))
        else future.complete(bundle)
    }

    companion object {
        private val waiting = ConcurrentHashMap<String, CompletableFuture<Bundle>>()

        internal fun run(context: Context, command: Intent, timeoutSec: Int = 35): String { // X32: lambe/opt-in timeout caller tay karega
            val id = UUID.randomUUID().toString()
            val flags = PendingIntent.FLAG_ONE_SHOT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val callback = PendingIntent.getBroadcast(context, 0,
                Intent(context, TermuxResultReceiver::class.java).setAction(id), flags)
            val future = CompletableFuture<Bundle>()
            waiting[id] = future
            try {
                command.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", callback)
                check(context.startService(command) != null) { "Termux command service unavailable" }
                val result = future.get(timeoutSec.coerceIn(5, 180).toLong(), TimeUnit.SECONDS)
                val code = result.getInt("exitCode", -1)
                val err = result.getInt("err", 0)
                val output = listOf("stdout", "stderr", "errmsg").joinToString("\n") { key ->
                    "$key: ${result.getString(key).orEmpty().take(2000)}"
                }
                return "Termux exit=$code err=$err\n$output"
            } catch (_: java.util.concurrent.TimeoutException) {
                error("Termux timeout: outcome unknown. Not retrying.")
            } finally {
                waiting.remove(id)
                callback.cancel()
            }
        }
    }
}
