package radio.yl3ask.ft8yl.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.database.DatabaseOpr
import radio.yl3ask.ft8yl.log.ImportSharedLogs
import radio.yl3ask.ft8yl.log.LogTransfer
import radio.yl3ask.ft8yl.log.ShareLogs

/**
 * The log screen's state, scoped to the activity: the query, its filter and list style survive
 * rotation and tab changes, and so do a running export and import. An import keeps writing to
 * the log even after the activity is gone.
 */
class LogViewModel(application: Application) : AndroidViewModel(application) {
    data class Query(
        @JvmField val key: String = "",
        /** 0 all, 1 confirmed, 2 unconfirmed. */
        @JvmField val filter: Int = 0,
        @JvmField val showCallsigns: Boolean = false,
    )

    private val query = MutableStateFlow(Query())
    val queries: StateFlow<Query> = query.asStateFlow()
    val current: Query get() = query.value

    val export = LogTransfer("log-export")
    val import = LogTransfer("log-import")

    private val shareFile = MutableStateFlow<File?>(null)

    /** A finished export waiting for the share chooser. */
    val exported: StateFlow<File?> = shareFile.asStateFlow()

    fun search(key: String) = query.update { it.copy(key = key) }
    fun setFilter(filter: Int) = query.update { it.copy(filter = filter) }
    fun toggleListStyle() = query.update { it.copy(showCallsigns = !it.showCallsigns) }

    private fun database() = DatabaseOpr.getInstance(getApplication(), "data.db")

    /** Export the logs matching the current query; ignored while an export runs. */
    fun share(): Boolean {
        val app = getApplication<Application>()
        val (key, filter) = query.value
        return export.start { events ->
            val file = GeneralVariables.writeToTempFile(app, GeneralVariables.APP_NAME, ".txt", "")
            ShareLogs().writeLogs(database().db, key, filter, file, events)
            if (!export.cancelled) shareFile.value = file
        }
    }

    /** The share chooser opened for this file. */
    fun shared(file: File) {
        shareFile.compareAndSet(file, null)
    }

    /** Import a shared log file; ignored while an import runs. */
    fun importLog(uri: Uri): Boolean {
        val resolver = getApplication<Application>().contentResolver
        return import.start { events ->
            val stream = resolver.openInputStream(uri) ?: throw IllegalStateException("Cannot open $uri")
            ImportSharedLogs(database()).doImport(stream, events)
        }
    }

    override fun onCleared() {
        export.cancel() // nobody is left to share it with; an import finishes on its own
    }
}
