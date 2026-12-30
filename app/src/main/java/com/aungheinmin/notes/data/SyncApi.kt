package com.aungheinmin.notes.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object SyncKind {
    const val FOLDER = "folder"
    const val LABEL = "label"
    const val NOTE = "note"

    /** Only kept on this phone: the version of a note being sent, in case the server stores it but its answer is lost. */
    const val NOTE_SENDING = "note-sending"
}

data class SyncFolder(val uid: String, val name: String, val changedAt: Long)

data class SyncLabel(val uid: String, val name: String, val changedAt: Long)

/**
 * [doc] is the rich content JSON, carried as an opaque string. A non-null [deletedAt] is Recently Deleted. This app
 * always sends [priority] and [budget]; they are null only when the server doesn't know them.
 */
data class SyncNote(
    val uid: String,
    val folderUid: String,
    val body: String,
    val doc: String?,
    val pinned: Boolean,
    val color: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val changedAt: Long,
    val deletedAt: Long?,
    val labelUids: List<String>,
    val priority: Boolean? = null,
    val budget: Long? = null,
)

data class SyncDeleted(val kind: String, val uid: String, val deletedAt: Long)

/** [values] holds only strings and booleans. */
data class SyncSettings(val values: Map<String, Any>, val changedAt: Long)

/** The body of `POST /api/sync`. Also the shape of its response, apart from [SyncResponse.cursor] and `more`. */
data class SyncRequest(
    val since: Long,
    val folders: List<SyncFolder> = emptyList(),
    val labels: List<SyncLabel> = emptyList(),
    val notes: List<SyncNote> = emptyList(),
    val deleted: List<SyncDeleted> = emptyList(),
    val settings: SyncSettings? = null,
) {
    val itemCount: Int get() = folders.size + labels.size + notes.size + deleted.size

    fun toJson(): String = JSONObject()
        .put("since", since)
        .putItems(folders, labels, notes, deleted, settings)
        .toString()

    companion object {
        fun parse(json: String): SyncRequest = parsing {
            val o = JSONObject(json)
            val items = SyncResponse.items(o)
            SyncRequest(o.optLong("since", 0), items.folders, items.labels, items.notes, items.deleted, items.settings)
        }
    }
}

data class SyncResponse(
    val cursor: Long,
    val more: Boolean,
    val folders: List<SyncFolder> = emptyList(),
    val labels: List<SyncLabel> = emptyList(),
    val notes: List<SyncNote> = emptyList(),
    val deleted: List<SyncDeleted> = emptyList(),
    val settings: SyncSettings? = null,
) {
    fun toJson(): String = JSONObject()
        .put("cursor", cursor)
        .put("more", more)
        .putItems(folders, labels, notes, deleted, settings)
        .toString()

    /** These pages read one after another, as one. An item in more than one keeps its latest copy. */
    fun followedBy(next: SyncResponse): SyncResponse {
        fun <T> join(a: List<T>, b: List<T>, key: (T) -> String) = (b + a).distinctBy(key)
        return SyncResponse(
            cursor = next.cursor,
            more = next.more,
            folders = join(folders, next.folders) { it.uid },
            labels = join(labels, next.labels) { it.uid },
            notes = join(notes, next.notes) { it.uid },
            deleted = join(deleted, next.deleted) { it.kind + ":" + it.uid },
            settings = next.settings ?: settings,
        )
    }

    companion object {
        fun parse(json: String): SyncResponse = parsing {
            val o = JSONObject(json)
            val items = items(o)
            SyncResponse(o.getLong("cursor"), o.getBoolean("more"), items.folders, items.labels, items.notes, items.deleted, items.settings)
        }

        internal fun items(o: JSONObject): SyncRequest = SyncRequest(
            since = 0,
            folders = o.objects("folders").map { SyncFolder(it.getString("uid"), it.getString("name"), it.getLong("changedAt")) },
            labels = o.objects("labels").map { SyncLabel(it.getString("uid"), it.getString("name"), it.getLong("changedAt")) },
            notes = o.objects("notes").map(::noteFromJson),
            deleted = o.objects("deleted").map { SyncDeleted(it.getString("kind"), it.getString("uid"), it.getLong("deletedAt")) },
            settings = o.optJSONObject("settings")?.let { s ->
                val values = s.getJSONObject("values")
                SyncSettings(
                    values.keys().asSequence().mapNotNull { k -> (values.get(k) as? String ?: values.get(k) as? Boolean)?.let { k to it } }.toMap(),
                    s.getLong("changedAt"),
                )
            },
        )

        private fun noteFromJson(o: JSONObject) = SyncNote(
            uid = o.getString("uid"),
            folderUid = o.optString("folderUid").takeIf { !o.isNull("folderUid") && it.isNotEmpty() } ?: DEFAULT_FOLDER_UID,
            body = o.getString("body"),
            doc = if (o.isNull("doc")) null else o.getString("doc"),
            pinned = o.optBoolean("pinned"),
            color = o.optInt("color"),
            createdAt = o.getLong("createdAt"),
            updatedAt = o.getLong("updatedAt"),
            changedAt = o.getLong("changedAt"),
            deletedAt = if (o.isNull("deletedAt")) null else o.getLong("deletedAt"),
            labelUids = o.optJSONArray("labelUids")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            priority = if (o.isNull("priority")) null else o.getBoolean("priority"),
            budget = if (o.isNull("budget")) null else o.getLong("budget").coerceAtLeast(0),
        )

        private fun JSONObject.objects(name: String): List<JSONObject> {
            val a = optJSONArray(name) ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it) }
        }
    }
}

/** The server's reply wasn't the agreed shape. Not worth retrying. */
class SyncFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

private inline fun <T> parsing(block: () -> T): T = try {
    block()
} catch (e: JSONException) {
    throw SyncFormatException("Unexpected sync response: ${e.message}", e)
}

internal fun SyncFolder.toJson(): JSONObject = JSONObject().put("uid", uid).put("name", name).put("changedAt", changedAt)

internal fun SyncLabel.toJson(): JSONObject = JSONObject().put("uid", uid).put("name", name).put("changedAt", changedAt)

internal fun SyncNote.toJson(): JSONObject = JSONObject()
    .put("uid", uid)
    .put("folderUid", folderUid)
    .put("body", body)
    .put("doc", doc ?: JSONObject.NULL)
    .put("pinned", pinned)
    .put("color", color)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)
    .put("changedAt", changedAt)
    .put("deletedAt", deletedAt ?: JSONObject.NULL)
    .put("labelUids", JSONArray(labelUids))
    .apply { priority?.let { put("priority", it) } }
    .apply { budget?.let { put("budget", it) } }

internal fun SyncDeleted.toJson(): JSONObject = JSONObject().put("kind", kind).put("uid", uid).put("deletedAt", deletedAt)

internal fun SyncSettings.toJson(): JSONObject = JSONObject().put("values", JSONObject(values)).put("changedAt", changedAt)

private fun JSONObject.putItems(
    folders: List<SyncFolder>,
    labels: List<SyncLabel>,
    notes: List<SyncNote>,
    deleted: List<SyncDeleted>,
    settings: SyncSettings?,
): JSONObject = this
    .put("folders", JSONArray(folders.map { it.toJson() }))
    .put("labels", JSONArray(labels.map { it.toJson() }))
    .put("notes", JSONArray(notes.map { it.toJson() }))
    .put("deleted", JSONArray(deleted.map { it.toJson() }))
    .put("settings", settings?.toJson() ?: JSONObject.NULL)

/** One `POST /api/sync`. Throws [AuthApiException] for an error status and [java.io.IOException] for network failures. */
fun interface SyncTransport {
    suspend fun post(token: String, body: String): String
}

class HttpSyncTransport(baseUrl: String, private val timeoutMs: Long = TIMEOUT_MS) : SyncTransport {
    private val url = baseUrl.trimEnd('/') + "/api/sync"

    override suspend fun post(token: String, body: String): String = coroutineScope {
        val connection = URL(url).openConnection() as HttpURLConnection
        // HttpURLConnection has no limit on the whole exchange, and a blocked read ignores cancellation, so
        // disconnecting is what ends it: on time running out, or when the caller stops waiting.
        val watchdog = launch {
            try {
                delay(timeoutMs)
            } finally {
                connection.disconnect()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                connection.requestMethod = "POST"
                connection.connectTimeout = timeoutMs.toInt()
                connection.readTimeout = timeoutMs.toInt()
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) throw AuthApiException(status, parseErrorCode(text))
                text
            }
        } finally {
            watchdog.cancel()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
