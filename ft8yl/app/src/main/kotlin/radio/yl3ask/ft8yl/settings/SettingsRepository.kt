package radio.yl3ask.ft8yl.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Upload, logging and transmit volume settings, one immutable snapshot. Defaults match a fresh install. */
data class Settings(
    @JvmField val pskReporter: Boolean = true,
    @JvmField val wavelog: Boolean = false,
    @JvmField val wavelogUrl: String = "",
    @JvmField val wavelogApiKey: String = "",
    @JvmField val wavelogStationId: String = "",
    @JvmField val wavelogUploadPeriod: Int = 0,
    @JvmField val qrz: Boolean = false,
    @JvmField val qrzApiKey: String = "",
    @JvmField val qrzUploadPeriod: Int = 0,
    @JvmField val saveDecodes: Boolean = false,
    @JvmField val saveSwlQsos: Boolean = false,
    /** Transmit audio level, 0 to 1. */
    @JvmField val volume: Float = 0.8f,
)

/**
 * Owns [Settings]: readers take [settings]; only the setters here change it. Each change writes
 * its config-table key once, in the order the changes were made. Keys and formats are the ones
 * the config table already holds.
 */
class SettingsRepository(private val store: Store) {
    fun interface Store {
        /** Persist one config row; [secret] values are stored encrypted. */
        fun write(key: String, value: String, secret: Boolean)
    }

    private val state = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = state.asStateFlow()
    val current: Settings get() = state.value
    /** How many collectors are watching; a closed session or dialog must leave none of its own. */
    val observers: StateFlow<Int> = state.subscriptionCount

    /** A saved config row, secrets already decrypted. False when the key is not in this group. */
    fun load(key: String, value: String): Boolean {
        val change: (Settings) -> Settings = when (key.lowercase()) {
            "spotpsk" -> { s -> s.copy(pskReporter = value == "1") }
            "enablewavelog" -> { s -> s.copy(wavelog = value == "1") }
            "wavelogurl" -> { s -> s.copy(wavelogUrl = value) }
            "wavelogapikey" -> { s -> s.copy(wavelogApiKey = value) }
            "wavelogstationid" -> { s -> s.copy(wavelogStationId = value) }
            "waveloguploadopt" -> { s -> s.copy(wavelogUploadPeriod = period(value)) }
            "enableqrz" -> { s -> s.copy(qrz = value == "1") }
            "qrzapikey" -> { s -> s.copy(qrzApiKey = value) }
            "qrzuploadopt" -> { s -> s.copy(qrzUploadPeriod = period(value)) }
            "saveswl" -> { s -> s.copy(saveDecodes = value == "1") }
            "saveswlqso" -> { s -> s.copy(saveSwlQsos = value == "1") }
            "volumevalue" -> { s -> s.copy(volume = volume(value)) }
            else -> return false
        }
        synchronized(this) { state.value = change(state.value) }
        return true
    }

    fun setPskReporter(on: Boolean) = edit("spotPSK", flag(on)) { it.copy(pskReporter = on) }
    fun setWavelog(on: Boolean) = edit("enableWavelog", flag(on)) { it.copy(wavelog = on) }
    fun setWavelogUrl(url: String) = edit("wavelogUrl", url.trim()) { it.copy(wavelogUrl = url.trim()) }
    fun setWavelogApiKey(key: String) =
        edit("wavelogApiKey", key.trim(), secret = true) { it.copy(wavelogApiKey = key.trim()) }
    fun setWavelogStationId(id: String) =
        edit("wavelogStationId", id.trim()) { it.copy(wavelogStationId = id.trim()) }
    fun setWavelogUploadPeriod(option: Int) =
        edit("wavelogUploadOpt", option.toString()) { it.copy(wavelogUploadPeriod = option) }
    fun setQrz(on: Boolean) = edit("enableQRZ", flag(on)) { it.copy(qrz = on) }
    fun setQrzApiKey(key: String) = edit("qrzApiKey", key, secret = true) { it.copy(qrzApiKey = key) }
    fun setQrzUploadPeriod(option: Int) =
        edit("qrzUploadOpt", option.toString()) { it.copy(qrzUploadPeriod = option) }
    fun setSaveDecodes(on: Boolean) = edit("saveSWL", flag(on)) { it.copy(saveDecodes = on) }
    fun setSaveSwlQsos(on: Boolean) = edit("saveSWLQSO", flag(on)) { it.copy(saveSwlQsos = on) }

    /** A volume the user chose, in whole percent as it is saved. */
    fun setVolumePercent(percent: Int) {
        val level = percent.coerceIn(0, 100)
        edit("volumeValue", level.toString()) { it.copy(volume = level / 100f) }
    }

    // One lock orders the snapshot and the write together, so the last change wins in both.
    @Synchronized
    private fun edit(key: String, stored: String, secret: Boolean = false, change: (Settings) -> Settings) {
        state.value = change(state.value)
        store.write(key, stored, secret)
    }

    private companion object {
        fun flag(on: Boolean) = if (on) "1" else "0"

        /** Bulk upload periods 0 to 3; anything else, as before, means 0. */
        fun period(saved: String) = saved.trim().toIntOrNull()?.takeIf { it in 0..3 } ?: 0

        /** Saved as a percent; empty or unreadable means the 80% default. */
        fun volume(saved: String) = saved.trim().toFloatOrNull()?.let { it / 100f } ?: 0.8f
    }
}
