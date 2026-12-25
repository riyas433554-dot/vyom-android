package com.hermes.assistant

/**
 * Single source of truth for the approved Vyom HUD navigation and visual states.
 * Screen implementations may be staged; a destination marked enabled=false is
 * deliberately visible as planned, never represented as a working feature.
 */
internal object VyomDesignSpec {
    const val BACKGROUND = 0xFF0E0E13.toInt()
    const val GLASS = 0xFF16161F.toInt()
    const val CYAN = 0xFF22D3EE.toInt()
    const val VIOLET = 0xFF8B5CF6.toInt()
    const val AMBER = 0xFFFBBF24.toInt()
    const val GREEN = 0xFF34D399.toInt()
    const val ROSE = 0xFFF43F5E.toInt()
    const val TEXT_PRIMARY = 0xFFE8E8EF.toInt()
    const val TEXT_SECONDARY = 0xFF9C9CAD.toInt()
    const val CARD = 0xC71C1C26.toInt()

    /** 8-point spacing grid (4 = half-step). New layout spacing snaps to these steps. */
    val spacingGridDp = listOf(4, 8, 16, 24, 32, 48)

    /** Type scale in sp, caption → display. */
    val typeScaleSp = listOf(10, 12, 14, 16, 18, 24, 32, 40)

    /** Settings hub: grouped by function instead of one long Profile screen. */
    data class SettingsHubGroup(val id: String, val title: String, val subtitle: String, val destinations: List<String>)

    val settingsHubGroups = listOf(
        SettingsHubGroup("assistant", "ASSISTANT CONTROL", "planner, tasks, skills, app access",
            listOf("assistant_control", "automations", "control", "skills", "permissions")),
        SettingsHubGroup("brain", "BRAIN", "memory, instructions, voice, model",
            listOf("memory", "instructions", "voice", "capabilities")),
        SettingsHubGroup("safety", "SAFETY", "autonomy, audit, live activity, approved contacts",
            listOf("autonomy", "audit", "activity", "contacts")),
        SettingsHubGroup("system", "SYSTEM", "factory, diagnostics, setup, editor",
            listOf("factory", "diagnostics", "system", "connections"))
    )

    data class NavItem(
        val id: String,
        val label: String,
        val section: String = "",
        val enabled: Boolean = true
    )

    val bottomNavigation = listOf(
        NavItem("home", "Home"),
        NavItem("chat", "Chat"),
        NavItem("live", "Live"),
        NavItem("tasks", "Tasks"),
        NavItem("profile", "Profile")
    )

    data class SkillItem(
        val id: String,
        val label: String,
        val description: String,
        val risk: String = "SAFE"
    )

    val deviceSkills = listOf(
        SkillItem("open_app", "Open apps", "Launch an installed app from the Android launcher."),
        SkillItem("volume", "Media volume", "Raise, lower, mute or set media volume."),
        SkillItem("torch", "Torch", "Turn the device flashlight on or off."),
        SkillItem("settings", "System settings panels", "Open Android settings screens; changes remain user-controlled."),
        SkillItem("ui_agent", "App UI automation", "Bounded Accessibility/OCR interaction in apps you explicitly allow. Requires Android Accessibility and a configured planner.", "CONFIRM")
    )

    fun visibleDrawerItems(query: String = ""): List<NavItem> {
        val normalized = query.trim()
        return drawerItems.filter { it.enabled }.filter { item ->
            normalized.isBlank() ||
                item.label.contains(normalized, ignoreCase = true) ||
                item.section.contains(normalized, ignoreCase = true)
        }
    }

    val drawerItems = listOf(
        NavItem("home", "Home", "Workspace"),
        NavItem("automations", "Task queue", "Workspace", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("factory", "Vyom Factory", "Workspace", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("animations", "Animations", "Workspace", false),
        NavItem("videos", "Videos", "Workspace", false),
        NavItem("images", "Images", "Workspace", false),
        NavItem("vfx", "VFX", "Workspace", false),
        NavItem("cgi", "CGI", "Workspace", false),
        NavItem("sfx", "SFX", "Workspace", false),
        NavItem("tasks", "Tasks", "Assistant"),
        NavItem("control", "Control", "Assistant"),
        NavItem("assistant_control", "Assistant Control", "Assistant", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("skills", "Skills", "Assistant"),
        NavItem("contacts", "Contacts", "Assistant"),
        NavItem("connections", "Connections", "Assistant", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("audit", "Audit log", "Assistant", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("activity", "Live activity", "Assistant"),
        NavItem("permissions", "Setup permissions", "Assistant"),
        NavItem("memory", "Memory", "Brain"),
        NavItem("instructions", "Instructions", "Brain", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("voice", "Voice", "Brain"),
        NavItem("capabilities", "Capabilities", "Brain", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("system", "System", "System", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("autonomy", "Autonomy", "System"),
        NavItem("diagnostics", "Diagnostics", "System", false), // A3b: pruned from drawer (reachable via Settings hub)
        NavItem("icons", "Icons", "System", false),
        NavItem("settings", "Settings", "System")
    )

    enum class OrbState {
        READY, LISTENING, HEARING, THINKING, SPEAKING, MUTED,
        TASK_RUNNING, CONTROL_ACTIVE, CONFIRM_NEEDED, ERROR, OFFLINE
    }

    fun orbAccent(state: OrbState): Int = when (state) {
        OrbState.READY, OrbState.LISTENING, OrbState.HEARING -> CYAN
        OrbState.THINKING, OrbState.SPEAKING -> VIOLET
        OrbState.TASK_RUNNING, OrbState.CONTROL_ACTIVE, OrbState.CONFIRM_NEEDED -> AMBER
        OrbState.MUTED, OrbState.OFFLINE -> TEXT_SECONDARY
        OrbState.ERROR -> ROSE
    }

    /** Renderer modes: cyan=0, amber=1, violet=2, green=3, muted/offline=4, error=5. */
    fun orbMode(state: OrbState): Int = when (state) {
        OrbState.READY, OrbState.LISTENING, OrbState.HEARING -> 0
        OrbState.TASK_RUNNING, OrbState.CONTROL_ACTIVE, OrbState.CONFIRM_NEEDED -> 1
        OrbState.THINKING, OrbState.SPEAKING -> 2
        OrbState.MUTED, OrbState.OFFLINE -> 4
        OrbState.ERROR -> 5
    }

    fun taskStatusAccent(status: String): Int = when (status.trim().lowercase()) {
        "queued", "pending", "running", "in_progress", "processing", "working" -> AMBER
        "done", "success", "completed" -> GREEN
        "failed", "error", "cancelled" -> ROSE
        else -> TEXT_SECONDARY
    }
}
