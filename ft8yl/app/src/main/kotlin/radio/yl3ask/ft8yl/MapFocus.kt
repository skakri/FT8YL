package radio.yl3ask.ft8yl

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import radio.yl3ask.ft8yl.log.QSLRecordStr

/** What the Map tab draws: live activity, the contacts a log search finds, or one contact. */
sealed interface MapView {
    data object Live : MapView

    /** [filter] as on the log screen: 0 all, 1 confirmed, 2 unconfirmed. */
    data class Logs(@JvmField val key: String, @JvmField val filter: Int) : MapView

    class Contact(@JvmField val record: QSLRecordStr) : MapView
}

/** QSO Logs sets what the map shows. Owned by the session, so it outlives a rotation. */
class MapFocus {
    private val shown = MutableStateFlow<MapView>(MapView.Live)
    val state: StateFlow<MapView> = shown.asStateFlow()

    fun showLogs(key: String, filter: Int) {
        shown.value = MapView.Logs(key, filter)
    }

    fun showContact(record: QSLRecordStr) {
        shown.value = MapView.Contact(record)
    }

    fun showLive() {
        shown.value = MapView.Live
    }
}

/** The banner's text, or null for the live map. */
fun mapViewTitle(context: Context, view: MapView): String? = when (view) {
    MapView.Live -> null

    is MapView.Contact -> view.record.call

    is MapView.Logs -> {
        val logs = if (view.key.isEmpty()) {
            context.getString(R.string.map_logs_all)
        } else {
            context.getString(R.string.map_logs_query, view.key)
        }
        when (view.filter) {
            1 -> context.getString(R.string.map_confirmed_only, logs)
            2 -> context.getString(R.string.map_unconfirmed_only, logs)
            else -> logs
        }
    }
}
