package radio.yl3ask.ft8yl.settings

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import radio.yl3ask.ft8yl.OperatorWatchdog
import radio.yl3ask.ft8yl.connector.ConnectMode
import radio.yl3ask.ft8yl.database.ControlMode
import radio.yl3ask.ft8yl.digibrig.HamlibModels

/** Immutable process preferences. Defaults match a fresh install. */
data class Settings(
    @JvmField val pskReporter: Boolean = true,
    /** PSK Reporter spots on the map, and whether they keep arriving while it is closed. */
    @JvmField val mapSpots: Boolean = true,
    @JvmField val keepSpots: Boolean = true,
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

    // Station
    @JvmField val myCallsign: String = "",
    @JvmField val myMaidenheadGrid: String = "",
    @JvmField val antenna: String = "",
    @JvmField val gpsPrecision: Int = 1,
    @JvmField val sotamat: String = "",
    @JvmField val toModifier: String = "",

    // Rig and connection
    @JvmField val hamlibModel: Int = 0,
    @JvmField val g90Acc: Boolean = false,
    @JvmField val civAddress: Int = 0xa4,
    @JvmField val baudRate: Int = 19200,
    @JvmField val serialDataBits: Int = 8,
    @JvmField val serialStopBits: Int = 1,
    @JvmField val serialParity: Int = 0,
    @JvmField val controlMode: Int = ControlMode.VOX,
    @JvmField val connectMode: Int = ConnectMode.USB_CABLE,
    @JvmField val btName: String = "",
    @JvmField val modelNo: Int = 0,
    @JvmField val instructionSet: Int = 0,
    @JvmField val rigName: String = "",
    @JvmField val icomIp: String = "255.255.255.255",
    @JvmField val icomUdpPort: Int = 50001,
    @JvmField val icomUserName: String = "ic705",
    @JvmField val icomPassword: String = "",
    @JvmField val flexMaxRfPower: Int = 10,
    @JvmField val flexMaxTunePower: Int = 10,

    // Operating defaults
    @JvmField val phoneModulation: String = "USB",
    @JvmField val digitalModulation: String = "PKTUSB",
    @JvmField val digitalReceiveRate: Int = 12000,
    @JvmField val synFrequency: Boolean = false,
    @JvmField val transmitDelay: Int = 500,
    @JvmField val pttDelay: Int = 100,
    @JvmField val launchSupervision: Int = OperatorWatchdog.DEFAULT_MS,
    @JvmField val noReplyLimit: Int = 0,
    @JvmField val autoFollowCQ: Boolean = false,
    @JvmField val contestMode: Boolean = false,
    @JvmField val huntCallsCq: Boolean = false,
    @JvmField val callFirst: Boolean = true,
    @JvmField val stopAfterContact: Boolean = true,
    @JvmField val autoFollowCQOrder: Int = 0,
    @JvmField val qsoFilterOpt: Int = 0,
    @JvmField val deepDecodeMode: Int = 1,
    @JvmField val swrAlcAlert: Boolean = true,
    @JvmField val audioOutput32Bit: Boolean = true,
    @JvmField val audioSampleRate: Int = 12000,
    @JvmField val simpleCallItemMode: Boolean = false,
    @JvmField val vibrateOn73: Boolean = true,
    @JvmField val autoAfNoiseFloor: Boolean = true,
    @JvmField val useMiles: Boolean = false,
) {
    // A snapshot contains credentials. Keep them out of diagnostics and assertion messages.
    override fun toString() = "Settings(<redacted>)"

    fun modulation(phone: Boolean) = if (phone) phoneModulation else digitalModulation
    fun grid4() = myMaidenheadGrid.take(4)
    fun displayGrid() = myMaidenheadGrid.take(gpsPrecision * 2 + 4)
}

/**
 * One writer for process preferences. Preserve the existing config rows and typed
 * SharedPreferences keys. Serialize edits with their writes, including grouped rig changes.
 */
class SettingsRepository @JvmOverloads constructor(
    private val store: Store,
    private val hamlib: SharedPreferences? = null,
    private val modes: SharedPreferences? = null,
) {
    fun interface Store {
        /** Persist one config row; [secret] values are stored encrypted. */
        fun write(key: String, value: String, secret: Boolean)
    }

    private val state = MutableStateFlow(
        Settings(
            hamlibModel = hamlib?.getInt(HamlibModels.MODEL_ID, 0) ?: 0,
            phoneModulation = modes?.getString("phone", "USB") ?: "USB",
            digitalModulation = modes?.getString("mgm", "PKTUSB") ?: "PKTUSB",
            digitalReceiveRate = modes?.getInt("digibrig_rx_hz", 12000) ?: 12000,
            g90Acc = hamlib?.getBoolean(HamlibModels.G90_ACC, false) ?: false
        )
    )
    val settings: StateFlow<Settings> = state.asStateFlow()
    val current: Settings get() = state.value
    val volume = settings.map { it.volume }.distinctUntilChanged()
    val mapSpots = settings.map { it.mapSpots }.distinctUntilChanged()
    val grid = settings.map { it.myMaidenheadGrid }.distinctUntilChanged()
    val bluetoothCat = settings.map {
        it.controlMode == ControlMode.CAT && it.connectMode == ConnectMode.BLUE_TOOTH
    }.distinctUntilChanged()

    /** How many collectors are watching; a closed session or dialog must leave none of its own. */
    val observers: StateFlow<Int> = state.subscriptionCount

    /** A saved config row, secrets already decrypted. False when the key is not in this group. */
    @Synchronized
    fun load(key: String, value: String): Boolean {
        val saved = current
        state.value = when (key.lowercase()) {
            "spotpsk" -> saved.copy(pskReporter = value == "1")
            "tracker_map_spots" -> saved.copy(mapSpots = value != "0")
            "keepspots" -> saved.copy(keepSpots = value != "0")
            "enablewavelog" -> saved.copy(wavelog = value == "1")
            "wavelogurl" -> saved.copy(wavelogUrl = value)
            "wavelogapikey" -> saved.copy(wavelogApiKey = value)
            "wavelogstationid" -> saved.copy(wavelogStationId = value)
            "waveloguploadopt" -> saved.copy(wavelogUploadPeriod = period(value))
            "enableqrz" -> saved.copy(qrz = value == "1")
            "qrzapikey" -> saved.copy(qrzApiKey = value)
            "qrzuploadopt" -> saved.copy(qrzUploadPeriod = period(value))
            "saveswl" -> saved.copy(saveDecodes = value == "1")
            "saveswlqso" -> saved.copy(saveSwlQsos = value == "1")
            "volumevalue" -> saved.copy(volume = volume(value))
            "callsign" -> saved.copy(myCallsign = value)
            "grid" -> saved.copy(myMaidenheadGrid = value)
            "antenna" -> saved.copy(antenna = value)
            "gpsprecision" -> saved.copy(gpsPrecision = value.toIntOrNull()?.takeIf { it in 0..3 } ?: 1)
            "sotamat" -> saved.copy(sotamat = value)
            "tomodifier" -> saved.copy(toModifier = value)
            "civ" -> saved.copy(civAddress = value.toIntOrNull(16) ?: 0xa4)
            "baudrate" -> saved.copy(baudRate = value.toIntOrNull() ?: 19200)
            "databits" -> saved.copy(serialDataBits = value.toIntOrNull() ?: 8)
            "stopbits" -> saved.copy(serialStopBits = value.toIntOrNull() ?: 1)
            "paritybits" -> saved.copy(serialParity = value.toIntOrNull() ?: 0)
            "ctrmode" -> saved.copy(controlMode = value.toIntOrNull() ?: ControlMode.VOX)
            "connectmode" -> saved.copy(connectMode = value.toIntOrNull() ?: ConnectMode.USB_CABLE)
            "btname" -> saved.copy(btName = value)
            "model" -> saved.copy(modelNo = value.toIntOrNull() ?: 0)
            "instruction" -> saved.copy(instructionSet = value.toIntOrNull() ?: 0)
            "rigname" -> saved.copy(rigName = value)
            "icomip" -> saved.copy(icomIp = value.ifEmpty { "255.255.255.255" })
            "icomport" -> saved.copy(icomUdpPort = value.toIntOrNull() ?: 50001)
            "icomusername" -> saved.copy(icomUserName = value.ifEmpty { "ic705" })
            "icompassword" -> saved.copy(icomPassword = value)
            "flexmaxrfpower" -> saved.copy(flexMaxRfPower = value.toIntOrNull() ?: 10)
            "flexmaxtunepower" -> saved.copy(flexMaxTunePower = value.toIntOrNull() ?: 10)
            "synfreq" -> saved.copy(synFrequency = value.isNotEmpty() && value != "0")
            "transdelay" -> saved.copy(transmitDelay = delay(value, 500))
            "pttdelay" -> saved.copy(pttDelay = value.toIntOrNull() ?: 100)
            "launchsupervision" -> saved.copy(launchSupervision = watchdog(value.trim().toLongOrNull() ?: 0))
            "noreplylimit" -> saved.copy(noReplyLimit = value.toIntOrNull() ?: 0)
            "callingautofollowcq" -> saved.copy(autoFollowCQ = value == "1")
            "contestmode" -> saved.copy(contestMode = value == "1")
            "huntcallscq" -> saved.copy(huntCallsCq = value == "1")
            "callfirst" -> saved.copy(callFirst = value != "0")
            "stopaftercontact" -> saved.copy(stopAfterContact = value != "0")
            "cqorderopt" -> saved.copy(autoFollowCQOrder = option(value))
            "qsofilteropt" -> saved.copy(qsoFilterOpt = option(value))
            "deepmode" -> saved.copy(deepDecodeMode = value.toIntOrNull() ?: 1)
            "swralert" -> saved.copy(swrAlcAlert = value == "1")
            "audiobits" -> saved.copy(audioOutput32Bit = value == "1")
            "audiorate" -> saved.copy(audioSampleRate = value.toIntOrNull() ?: 12000)
            "msgmode" -> saved.copy(simpleCallItemMode = value == "1")
            "vibrate73" -> saved.copy(vibrateOn73 = value != "0")
            "autoafnoisefloor" -> saved.copy(autoAfNoiseFloor = value != "0")
            "distanceunit" -> saved.copy(useMiles = value == "mi")
            else -> return false
        }
        return true
    }

    fun setMapSpots(on: Boolean) = edit("tracker_map_spots", flag(on)) { it.copy(mapSpots = on) }
    fun setKeepSpots(on: Boolean) = edit("keepSpots", flag(on)) { it.copy(keepSpots = on) }
    fun setPskReporter(on: Boolean) = edit("spotPSK", flag(on)) { it.copy(pskReporter = on) }
    fun setWavelog(on: Boolean) = edit("enableWavelog", flag(on)) { it.copy(wavelog = on) }
    fun setWavelogUrl(url: String) = edit("wavelogUrl", url.trim()) { it.copy(wavelogUrl = url.trim()) }
    fun setWavelogApiKey(key: String) =
        edit("wavelogApiKey", key.trim(), secret = true) { it.copy(wavelogApiKey = key.trim()) }
    fun setWavelogStationId(id: String) = edit("wavelogStationId", id.trim()) { it.copy(wavelogStationId = id.trim()) }
    fun setWavelogUploadPeriod(option: Int) =
        edit("wavelogUploadOpt", option.toString()) { it.copy(wavelogUploadPeriod = option) }
    fun setQrz(on: Boolean) = edit("enableQRZ", flag(on)) { it.copy(qrz = on) }
    fun setQrzApiKey(key: String) = edit("qrzApiKey", key, secret = true) { it.copy(qrzApiKey = key) }
    fun setQrzUploadPeriod(option: Int) = edit("qrzUploadOpt", option.toString()) { it.copy(qrzUploadPeriod = option) }
    fun setSaveDecodes(on: Boolean) = edit("saveSWL", flag(on)) { it.copy(saveDecodes = on) }
    fun setSaveSwlQsos(on: Boolean) = edit("saveSWLQSO", flag(on)) { it.copy(saveSwlQsos = on) }

    /** A volume the user chose, in whole percent as it is saved. */
    fun setVolumePercent(percent: Int) {
        val level = percent.coerceIn(0, 100)
        edit("volumeValue", level.toString()) { it.copy(volume = level / 100f) }
    }

    // Station
    fun setMyCallsign(value: String) = edit("callsign", value) { it.copy(myCallsign = value) }
    fun setMyMaidenheadGrid(value: String) = edit("grid", value) { it.copy(myMaidenheadGrid = value) }
    fun setAntenna(value: String) = edit("antenna", value) { it.copy(antenna = value) }
    fun setGpsPrecision(value: Int) = edit("gpsPrecision", value.toString()) { it.copy(gpsPrecision = value) }
    fun setSotamat(value: String) = edit("sotamat", value) { it.copy(sotamat = value) }
    fun setToModifier(value: String) = edit("toModifier", value) { it.copy(toModifier = value) }

    // Rig and connection
    @Synchronized
    fun setHamlibModel(id: Int) {
        hamlib?.edit()?.putInt(HamlibModels.MODEL_ID, id)?.apply()
        state.value = current.copy(hamlibModel = id)
    }

    @Synchronized
    fun setG90Acc(enabled: Boolean) {
        hamlib?.edit()?.putBoolean(HamlibModels.G90_ACC, enabled)?.apply()
        state.value = current.copy(g90Acc = enabled)
    }

    fun setCivAddress(value: Int) = edit("civ", value.toString(16).uppercase()) { it.copy(civAddress = value) }
    fun setBaudRate(value: Int) = edit("baudRate", value.toString()) { it.copy(baudRate = value) }
    fun setSerialDataBits(value: Int) = edit("dataBits", value.toString()) { it.copy(serialDataBits = value) }
    fun setSerialStopBits(value: Int) = edit("stopBits", value.toString()) { it.copy(serialStopBits = value) }

    @Synchronized
    fun resetSerialFormat() {
        store.write("dataBits", "8", false)
        store.write("stopBits", "1", false)
        store.write("parityBits", "0", false)
        state.value = current.copy(serialDataBits = 8, serialStopBits = 1, serialParity = 0)
    }

    fun setSerialParity(value: Int) = edit("parityBits", value.toString()) { it.copy(serialParity = value) }
    fun setControlMode(value: Int) = edit("ctrMode", value.toString()) { it.copy(controlMode = value) }
    fun setConnectMode(value: Int) = edit("connectMode", value.toString()) { it.copy(connectMode = value) }
    fun setBtName(value: String) = edit("btName", value) { it.copy(btName = value) }
    fun setIcomIp(value: String) = edit("icomIp", value) { it.copy(icomIp = value) }
    fun setIcomUdpPort(value: Int) = edit("icomPort", value.toString()) { it.copy(icomUdpPort = value) }
    fun setIcomUserName(value: String) = edit("icomUserName", value) { it.copy(icomUserName = value) }
    fun setIcomPassword(value: String) = edit("icomPassword", value) { it.copy(icomPassword = value) }
    fun setFlexMaxRfPower(value: Int) = edit("flexMaxRfPower", value.toString()) { it.copy(flexMaxRfPower = value) }
    fun setFlexMaxTunePower(value: Int) =
        edit("flexMaxTunePower", value.toString()) { it.copy(flexMaxTunePower = value) }

    // Operating defaults
    @Synchronized
    fun setModulation(phone: Boolean, mode: String) {
        modes?.edit()?.putString(if (phone) "phone" else "mgm", mode)?.apply()
        state.value = if (phone) current.copy(phoneModulation = mode) else current.copy(digitalModulation = mode)
    }

    @Synchronized
    fun setDigitalReceiveRate(hz: Int) {
        require(hz == 12000 || hz == 48000) { "Invalid audio rate" }
        modes?.edit()?.putInt("digibrig_rx_hz", hz)?.apply()
        state.value = current.copy(digitalReceiveRate = hz)
    }

    fun setSynFrequency(value: Boolean) = edit("synFreq", flag(value)) { it.copy(synFrequency = value) }
    fun setTransmitDelay(value: Int) = edit("transDelay", value.toString()) { it.copy(transmitDelay = value) }
    fun setPttDelay(value: Int) = edit("pttDelay", value.toString()) { it.copy(pttDelay = value) }
    fun setLaunchSupervision(value: Int) = watchdog(value.toLong()).let { ms ->
        edit("launchSupervision", ms.toString()) { it.copy(launchSupervision = ms) }
    }
    fun setNoReplyLimit(value: Int) = edit("noReplyLimit", value.toString()) { it.copy(noReplyLimit = value) }
    fun setAutoFollowCQ(value: Boolean) = edit("callingAutoFollowCQ", flag(value)) { it.copy(autoFollowCQ = value) }
    fun setContestMode(value: Boolean) = edit("contestMode", flag(value)) { it.copy(contestMode = value) }
    fun setHuntCallsCq(value: Boolean) = edit("huntCallsCq", flag(value)) { it.copy(huntCallsCq = value) }
    fun setCallFirst(value: Boolean) = edit("callFirst", flag(value)) { it.copy(callFirst = value) }
    fun setStopAfterContact(value: Boolean) =
        edit("stopAfterContact", flag(value)) { it.copy(stopAfterContact = value) }
    fun setAutoFollowCQOrder(value: Int) = edit("cqOrderOpt", value.toString()) { it.copy(autoFollowCQOrder = value) }
    fun setQsoFilterOpt(value: Int) = edit("qsoFilterOpt", value.toString()) { it.copy(qsoFilterOpt = value) }
    fun setDeepDecodeMode(value: Int) = edit("deepMode", value.toString()) { it.copy(deepDecodeMode = value) }
    fun setSwrAlcAlert(value: Boolean) = edit("swrAlert", flag(value)) { it.copy(swrAlcAlert = value) }
    fun setAudioSampleRate(value: Int) = edit("audioRate", value.toString()) { it.copy(audioSampleRate = value) }
    fun setSimpleCallItemMode(value: Boolean) = edit("msgMode", flag(value)) { it.copy(simpleCallItemMode = value) }
    fun setVibrateOn73(value: Boolean) = edit("vibrate73", flag(value)) { it.copy(vibrateOn73 = value) }
    fun setAutoAfNoiseFloor(value: Boolean) =
        edit("autoAfNoiseFloor", flag(value)) { it.copy(autoAfNoiseFloor = value) }
    fun setUseMiles(value: Boolean) = edit("distanceUnit", if (value) "mi" else "km") { it.copy(useMiles = value) }

    /** Resolve the saved name against the current model list without rewriting old rows. */
    @Synchronized
    fun resolveRig(index: Int, instruction: Int) {
        state.value = current.copy(modelNo = index, instructionSet = instruction)
    }

    @Synchronized
    fun selectRig(index: Int, name: String, instruction: Int, address: Int, baud: Int) {
        val next = current.copy(
            modelNo = index,
            rigName = name,
            instructionSet = instruction,
            civAddress = address,
            baudRate = baud
        )
        store.write("model", index.toString(), false)
        store.write("rigName", name, false)
        store.write("instruction", instruction.toString(), false)
        store.write("civ", address.toString(16).uppercase(), false)
        store.write("baudRate", baud.toString(), false)
        state.value = next
    }

    fun editTransmitDelay(text: String) = setTransmitDelay(delay(text, 1000))

    // One lock orders the snapshot and the write together, so the last change wins in both.
    @Synchronized
    private fun edit(key: String, stored: String, secret: Boolean = false, change: (Settings) -> Settings) {
        val next = change(current)
        // Enqueue before publishing. A main-thread collector may immediately issue another edit.
        store.write(key, stored, secret)
        state.value = next
    }

    private companion object {
        fun option(saved: String) = saved.trim().toIntOrNull()?.takeIf { it in 0..6 } ?: 0
        fun delay(text: String, fallback: Int) =
            text.takeIf { it.length in 1..4 && it.all { c -> c in '0'..'9' } }?.toInt() ?: fallback

        fun flag(on: Boolean) = if (on) "1" else "0"

        /** The operator watchdog cannot be off: 0, once offered, loads as the default, and longer values as 15 min. */
        fun watchdog(ms: Long) = OperatorWatchdog.validLimit(ms)

        /** Bulk upload periods 0 to 3; anything else, as before, means 0. */
        fun period(saved: String) = saved.trim().toIntOrNull()?.takeIf { it in 0..3 } ?: 0

        /** Saved as a percent; empty or unreadable means the 80% default. */
        fun volume(saved: String) = saved.trim().toFloatOrNull()?.let { it / 100f } ?: 0.8f
    }
}
