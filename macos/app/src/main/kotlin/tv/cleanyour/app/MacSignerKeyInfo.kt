package tv.cleanyour.app

import tv.cleanyour.adb.wire.AdbSigner
import tv.cleanyour.core.flows.KeyInfo

class MacSignerKeyInfo(private val signer: DeferredAdbSigner) : KeyInfo {
    private fun current(): AdbSigner? = signer.readyOrNull()
    override val fingerprint: String get() = current()?.fingerprint.orEmpty()
    override val backing: String get() = current()?.backing?.name.orEmpty()
    override suspend fun reset() = signer.reset()
}
