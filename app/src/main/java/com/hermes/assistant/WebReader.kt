package com.hermes.assistant

import android.net.Uri
import android.text.Html
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Public web search with bounded full-page extracts. Hosts cannot be supplied by the model. */
internal object WebReader {
    private const val API = "https://en.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&"
    private fun get(params: String): JSONObject {
        val c = URL(API + params).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "VyomAndroid/1.0 (https://github.com/riyas433554-dot/vyom-android)")
            check(c.responseCode == 200) { "Web HTTP ${c.responseCode}" }
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONObject("query")
        } finally { c.disconnect() }
    }

    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(12, TimeUnit.SECONDS).retryOnConnectionFailure(false)
            .dns(object : Dns {
                override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).filter { address ->
                    val first = address.address.first().toInt() and 255
                    !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress &&
                        !address.isSiteLocalAddress && !address.isMulticastAddress &&
                        if (address.address.size == 16) first in 32..63 else first in 1..223 && first != 100
                }
            }).build()
    }
    private fun html(url: String): String {
        val page = requireNotNull(url.toHttpUrlOrNull())
        require(page.isHttps && page.port == 443 && page.username.isEmpty() && page.password.isEmpty())
        return client.newCall(Request.Builder().url(page).build()).execute().use { response ->
            check(response.isSuccessful && response.header("Content-Type").orEmpty().startsWith("text/html"))
            response.peekBody(384 * 1024L).string()
        }
    }

    private val resultLink = Regex("""<a[^>]+class=["'][^"']*result__a[^"']*["'][^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val hidden = Regex("""(?is)<(script|style|nav|footer)\b[^>]*>.*?</\1>""")
    fun read(query: String): String {
        val results = runCatching { html("https://html.duckduckgo.com/html/?q=" + Uri.encode(query)) }.getOrDefault("")
        val pages = resultLink.findAll(results).map { it.groupValues[1].replace("&amp;", "&") }
            .map { Uri.parse(it).getQueryParameter("uddg") ?: it }.filter { it.startsWith("https://") }
            .distinct().take(3).mapNotNull { url ->
                runCatching {
                    val body = html(url).replace(hidden, " ")
                    val excerpt = Html.fromHtml(body, Html.FROM_HTML_MODE_COMPACT).toString()
                        .replace(Regex("""\s+"""), " ").trim().take(1350)
                    if (excerpt.length >= 80) "$url\n$excerpt" else null
                }.getOrNull()
            }.toList()
        return if (pages.isNotEmpty()) pages.joinToString("\n") else encyclopedia(query)
    }

    private fun encyclopedia(query: String): String {
        val hits = get("list=search&srlimit=3&srsearch=" + Uri.encode(query)).getJSONArray("search")
        if (hits.length() == 0) return "No Wikipedia results."
        val ids = (0 until hits.length()).joinToString("%7C") { hits.getJSONObject(it).getLong("pageid").toString() }
        val pages = get("prop=extracts&explaintext=1&exchars=1400&exlimit=3&pageids=$ids").getJSONArray("pages")
        return (0 until pages.length()).joinToString("\n") { i ->
            val page = pages.getJSONObject(i)
            val url = "https://en.wikipedia.org/?curid=${page.getLong("pageid")}"
            "${page.getString("title")} $url\n${page.getString("extract").take(1400)}"
        }
    }
}
