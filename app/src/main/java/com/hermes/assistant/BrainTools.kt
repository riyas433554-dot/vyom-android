package com.hermes.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Only accepts validated owner arguments. No shell interpolation, arbitrary paths or network hosts. */
internal object BrainTools {
    const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val HELP = "/device <goal> • /web <search> • /github owner/repo (public)\n/read name • /write name text (Vyom private files)\n/termux pwd, date, ls, df -h, mkdir name, rm filename (Termux home)"

    fun run(context: Context, request: BrainPolicy.Request): String {
        val target = request.target
        return when (request.tool) {
            BrainPolicy.Tool.GITHUB -> {
                val c = URL("https://api.github.com/repos/$target").openConnection() as HttpURLConnection
                try {
                    c.instanceFollowRedirects = false
                    c.connectTimeout = 10000
                    c.readTimeout = 15000
                    c.setRequestProperty("User-Agent", "Vyom-Android")
                    check(c.responseCode == 200) { "GitHub HTTP ${c.responseCode}" }
                    val repo = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    "${repo.getString("full_name")} • ${repo.getString("default_branch")} • ★ ${repo.getInt("stargazers_count")}\n${repo.optString("description")}\n${repo.getString("html_url")}"
                } finally { c.disconnect() }
            }
            BrainPolicy.Tool.READ, BrainPolicy.Tool.WRITE -> {
                val dir = File(context.filesDir, "owner-notes").apply { mkdirs() }
                val file = File(dir, target)
                check(file.canonicalFile.parentFile == dir.canonicalFile && file.name == target)
                val note = AtomicFile(file)
                if (request.tool == BrainPolicy.Tool.READ) {
                    check(file.length() <= 131072) { "File too large" }
                    note.readFully().decodeToString()
                } else {
                    val data = request.body.toByteArray()
                    val stream = note.startWrite()
                    try { stream.write(data); note.finishWrite(stream) }
                    catch (e: Exception) { note.failWrite(stream); throw e }
                    check(note.readFully().contentEquals(data))
                    "Saved and verified $target (${data.size} bytes)."
                }
            }
            BrainPolicy.Tool.WEB -> {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(target))))
                "Browser search requested; results unverified."
            }
            BrainPolicy.Tool.TERMUX -> {
                val args = target.split(' ')
                val prefix = "/data/data/com.termux/files"
                val command = Intent("com.termux.RUN_COMMAND").setClassName("com.termux", "com.termux.app.RunCommandService")
                    .putExtra("com.termux.RUN_COMMAND_PATH", "$prefix/usr/bin/${args.first()}")
                    .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args.drop(1).toTypedArray())
                    .putExtra("com.termux.RUN_COMMAND_WORKDIR", "$prefix/home")
                    .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                check(context.startService(command) != null) { "Termux command service unavailable" }
                "Dispatched to Termux; check its terminal for output. Result unverified."
            }
            BrainPolicy.Tool.NATIVE, BrainPolicy.Tool.DEVICE -> error("Use the device executor")
        }
    }
}
