package com.hermes.assistant

import org.json.JSONArray

internal object Perception {
    fun modal(pkg: String, tree: JSONArray): Boolean {
        if (pkg.endsWith(".permissioncontroller") || pkg.endsWith(".packageinstaller") || pkg == "android") return true
        val labels = mutableSetOf<String>()
        for (i in 0 until tree.length()) {
            val node = tree.getJSONObject(i)
            if (node.optString("class").endsWith("Dialog")) return true
            if (node.optBoolean("clickable")) labels += node.optString("text").trim().lowercase()
        }
        return ("allow" in labels && ("deny" in labels || "don’t allow" in labels || "don't allow" in labels)) ||
            (pkg == AppAccessPolicy.SYSTEM_UI_PACKAGE && "cancel" in labels)
    }

    fun needsVision(screen: AgentScreen, unchanged: Int): Boolean = screen.interactive < 3 || unchanged >= 2 ||
        screen.nodes.values.none { it.contains('*') && !it.endsWith("\"\"") }
}
