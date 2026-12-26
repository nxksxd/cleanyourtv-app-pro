package tv.cleanyour.macos.platform

/** macOS side services: user notifications through Notification Center and sleep prevention. */
object MacSystem {
    private val isMac = System.getProperty("os.name", "").lowercase().contains("mac")
    private var caffeinate: Process? = null
    private var lastKey: String? = null

    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    fun notify(title: String, body: String, dedupeKey: String? = null) {
        if (!isMac) return
        if (dedupeKey != null && dedupeKey == lastKey) return
        lastKey = dedupeKey
        val script = "display notification ${quote(body)} with title ${quote(title)}"
        runCatching { ProcessBuilder("osascript", "-e", script).start() }
    }

    /** Prevents idle sleep while a long plan is running, tied to this process's lifetime. */
    fun keepAwake(active: Boolean) {
        if (!isMac) return
        if (active) {
            if (caffeinate?.isAlive == true) return
            caffeinate = runCatching {
                ProcessBuilder("caffeinate", "-i", "-w", ProcessHandle.current().pid().toString())
                    .redirectErrorStream(true).start()
            }.getOrNull()
        } else {
            caffeinate?.destroy()
            caffeinate = null
            lastKey = null
        }
    }

    fun shutdown() = keepAwake(false)
}
