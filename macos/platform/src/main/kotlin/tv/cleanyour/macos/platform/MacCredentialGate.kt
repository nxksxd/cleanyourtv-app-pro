package tv.cleanyour.macos.platform

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.store.Clock
import tv.cleanyour.core.store.CredentialGate
import tv.cleanyour.core.store.GateIssuer
import tv.cleanyour.core.store.GateMethod
import tv.cleanyour.core.store.GatePass
import tv.cleanyour.core.store.GateResult

/** Confirmation gate on macOS: one system dialog, no password or secret is read by the app. */
class MacCredentialGate(
    private val clock: Clock,
    private val validityMs: Long = 10 * 60_000,
) : CredentialGate {
    @OptIn(GateIssuer::class)
    private fun pass(tvId: TvId, method: GateMethod): GatePass {
        val now = clock.nowMs()
        return GatePass(tvId, method, now, now + validityMs)
    }

    fun hasScreenLock(): Boolean = true

    override suspend fun confirm(tvId: TvId, title: String, subtitle: String): GateResult = withContext(Dispatchers.IO) {
        val script = "display dialog ${quote("$title\n\n$subtitle")} buttons {\"Cancel\", \"Continue\"} default button \"Continue\" with title \"Clean Your TV\""
        val proc = runCatching {
            ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start()
        }.getOrNull() ?: return@withContext GateResult.Failed
        val out = proc.inputStream.bufferedReader().use { it.readText() }
        val code = proc.waitFor()
        if (code == 0 && out.contains("button returned:Continue")) {
            GateResult.Passed(pass(tvId, GateMethod.DEVICE_CREDENTIAL))
        } else {
            GateResult.Failed
        }
    }

    private fun quote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
