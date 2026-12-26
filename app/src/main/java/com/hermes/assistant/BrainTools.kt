package com.hermes.assistant

import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Only accepts validated owner arguments. No shell interpolation, arbitrary paths or network hosts. */
internal object BrainTools {
    const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val HELP = "Try: Search the web for Kolkata • Run date in Termux • Read note todo.txt. Termux output may be summarized by NVIDIA.\n/device <goal> • /web <search> • /github owner/repo (public)\n/read name • /write name text (Vyom private files)\n/termux pwd, date, ls, df -h, mkdir name, rm filename (Termux home)\n/call number • /sms number message (owner-confirmed telecom; new numbers always ask)\n/whatsapp number-or-name message \u2022 /telegram @user message \u2022 /instagram user message (draft opens in that app; you tap send)\n/research <topic> (deep multi-angle search) \u2022 /autopolis (work status)\n/show (video|image|word) latest task artifact pop-up\n/image <prompt> banayega (NVIDIA FLUX)"

    fun run(context: Context, request: BrainPolicy.Request, overwrite: Boolean): String {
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
                    check(overwrite || !file.exists()) { "File appeared after authorization. Retry to approve replacing it." }
                    val data = request.body.toByteArray()
                    val stream = note.startWrite()
                    try { stream.write(data); note.finishWrite(stream) }
                    catch (e: Exception) { note.failWrite(stream); throw e }
                    check(note.readFully().contentEquals(data))
                    "Saved and verified $target (${data.size} bytes)."
                }
            }
            BrainPolicy.Tool.WEB -> WebReader.read(target)
            BrainPolicy.Tool.RESEARCH -> DeepResearcher.run(target)
            BrainPolicy.Tool.TERMUX -> {
                val args = target.split(' ')
                val prefix = "/data/data/com.termux/files"
                val command = Intent("com.termux.RUN_COMMAND").setClassName("com.termux", "com.termux.app.RunCommandService")
                    .putExtra("com.termux.RUN_COMMAND_PATH", "$prefix/usr/bin/${args.first()}")
                    .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args.drop(1).toTypedArray())
                    .putExtra("com.termux.RUN_COMMAND_WORKDIR", "$prefix/home")
                    .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                TermuxResultReceiver.run(context, command)
            }
            BrainPolicy.Tool.NATIVE, BrainPolicy.Tool.DEVICE -> error("Use the device executor")
            BrainPolicy.Tool.CALL, BrainPolicy.Tool.SMS -> error("Use the telecom executor")
            BrainPolicy.Tool.CONFIG -> error("Use the settings executor")
            BrainPolicy.Tool.CONNECT -> error("Use the connector executor")
            BrainPolicy.Tool.AUTOPOLIS -> error("Use the Autopolis status executor")
            BrainPolicy.Tool.ARTIFACT -> error("Use the artifact executor")
            BrainPolicy.Tool.HOMEASSISTANT -> error("Use the Home Assistant executor")
            BrainPolicy.Tool.IMAGE -> error("Use the image generation executor")
            BrainPolicy.Tool.OUTREACH -> error("Use the outreach executor")
            BrainPolicy.Tool.BROWSER -> error("Use the browser executor")
            BrainPolicy.Tool.SCREEN -> error("Use the screen capture executor")
            BrainPolicy.Tool.LEARN -> error("Use the learning executor")
            BrainPolicy.Tool.SKILL -> error("Use the skill executor")
            BrainPolicy.Tool.PANEL -> error("Use the panel executor")
        }
    }
}
