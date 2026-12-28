package com.aungheinmin.notes.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import com.aungheinmin.notes.NotesApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A release, as its `latest.json` describes it. The release workflow writes that file. */
data class AppUpdate(val version: String, val versionCode: Int, val url: String, val sha256: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    data object Installing : UpdateState

    /** Android wants the person to agree, on the screen that [intent] opens. */
    data class Confirm(val intent: Intent) : UpdateState
    data object Failed : UpdateState
}

/**
 * Finds newer releases on GitHub and installs them over this app. Android only accepts an APK signed with the same
 * key as the installed one, and never an older version, so a wrong file can't get in through here.
 */
class Updater(
    private val context: Context,
    private val scope: CoroutineScope,
    private val versionCode: Int,
    private val fetchLatest: suspend () -> String = ::fetchLatestRelease,
) {
    private val _available = MutableStateFlow<AppUpdate?>(null)
    val available: StateFlow<AppUpdate?> = _available.asStateFlow()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    @Volatile
    private var sessionId = NO_SESSION

    /** Whether the person has let this app install apps, which Android asks for once. */
    val canInstall: Boolean get() = context.packageManager.canRequestPackageInstalls()

    /** Whether there is a newer version. Throws [IOException] when that can't be found out. */
    suspend fun check(): Boolean {
        val latest = parseUpdate(fetchLatest())
        _available.value = latest.takeIf { it.versionCode > versionCode }
        return _available.value != null
    }

    fun checkQuietly() {
        scope.launch {
            try {
                check()
            } catch (e: IOException) {
            }
        }
    }

    fun install() {
        if (!_state.compareAndSet(UpdateState.Idle, UpdateState.Downloading(0))) return
        scope.launch {
            try {
                // Some Android versions kill the app when it is allowed to install apps, which forgets the last check.
                if (_available.value == null) check()
                val update = _available.value
                if (update == null) _state.value = UpdateState.Idle else withContext(Dispatchers.IO) { install(update) }
            } catch (e: IOException) {
                _state.value = UpdateState.Failed
            } catch (e: SecurityException) {
                _state.value = UpdateState.Failed
            }
        }
    }

    private fun install(update: AppUpdate) {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { abandon(installer, it.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        sessionId = id
        var committed = false
        try {
            installer.openSession(id).use { session ->
                download(update, session)
                _state.value = UpdateState.Installing
                session.commit(statusSender(id))
                committed = true
            }
        } finally {
            if (!committed) abandon(installer, id)
        }
    }

    private fun download(update: AppUpdate, session: PackageInstaller.Session) {
        val connection = openConnection(update.url)
        try {
            val total = connection.contentLengthLong
            val sha256 = connection.inputStream.use { input ->
                session.openWrite("update.apk", 0, total).use { output ->
                    copyWithSha256(input, output, total) { _state.value = UpdateState.Downloading(it) }
                        .also { session.fsync(output) }
                }
            }
            if (!sha256.equals(update.sha256, ignoreCase = true)) throw IOException("The download doesn't match the release")
        } finally {
            connection.disconnect()
        }
    }

    private fun statusSender(id: Int) = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, UpdateStatusReceiver::class.java),
        // Android fills in the result, so the intent has to be mutable.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
    ).intentSender

    /** On success Android has replaced the app and ended this process, so mostly the other results arrive. */
    fun onStatus(result: Intent) {
        if (result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION) != sessionId) return
        _state.value = when (result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(result, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let(UpdateState::Confirm) ?: UpdateState.Failed
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.Idle
            else -> UpdateState.Failed
        }
    }

    /** The screen has shown the failure or opened Android's confirmation, which goes on without the app. */
    fun stateShown() {
        _state.value = UpdateState.Idle
    }

    private fun abandon(installer: PackageInstaller, id: Int) {
        try {
            installer.abandonSession(id)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    private companion object {
        const val NO_SESSION = -1
    }
}

class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as NotesApp).updater?.onStatus(intent)
    }
}

/** Parses `latest.json`. Throws [IOException] if it isn't the expected shape. */
fun parseUpdate(json: String): AppUpdate = try {
    val root = JSONObject(json)
    AppUpdate(root.getString("version"), root.getInt("versionCode"), root.getString("url"), root.getString("sha256"))
} catch (e: JSONException) {
    throw IOException("Unexpected release file", e)
}

/** Returns the SHA-256 of what was copied, in hex. [onPercent] is only called when the whole percent changes. */
fun copyWithSha256(input: InputStream, output: OutputStream, total: Long, onPercent: (Int) -> Unit): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var done = 0L
    var shown = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
        digest.update(buffer, 0, read)
        done += read
        val percent = if (total > 0) (done * 100 / total).toInt() else 0
        if (percent > shown) {
            shown = percent
            onPercent(percent)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** GitHub points `releases/latest` at the newest release that isn't a pre-release. */
private const val LATEST_URL = "https://github.com/Aungheinminn/notes/releases/latest/download/latest.json"

private suspend fun fetchLatestRelease(): String = withContext(Dispatchers.IO) {
    val connection = openConnection(LATEST_URL)
    try {
        connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private fun openConnection(url: String): HttpURLConnection {
    if (!url.startsWith("https://")) throw IOException("Not an HTTPS address")
    return (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 15_000
    }
}
