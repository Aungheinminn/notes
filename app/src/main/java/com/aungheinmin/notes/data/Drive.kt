package com.aungheinmin.notes.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

/** Lets the app see and change only the files it made itself, here the readable copy in My Drive. */
const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

/** Drive answered with an error. 401 and 403 mean access was never given, has expired, or was taken back. */
class DriveException(val status: Int) : IOException("Google Drive answered HTTP $status")

/** Files in the app's hidden folder in Google Drive, by name. */
interface DriveFiles {
    suspend fun read(name: String): ByteArray?

    /** Creates the file, or replaces what it holds. */
    suspend fun write(name: String, bytes: ByteArray, mimeType: String)

    /** Renames [from] to [to], first deleting any file already called [to]. False when there is no [from]. */
    suspend fun rename(from: String, to: String): Boolean
}

/** Folders and files the app made in My Drive, by id. A file that is gone makes calls throw [DriveException] 404. */
interface DriveTree {
    /** False when the item was deleted or is in the trash. */
    suspend fun isLive(id: String): Boolean

    /** In My Drive's top level when [parent] is null. Returns the new folder's id. */
    suspend fun createFolder(name: String, parent: String?): String

    suspend fun createFile(name: String, parent: String, bytes: ByteArray, mimeType: String): String

    suspend fun updateFile(id: String, bytes: ByteArray, mimeType: String)

    /** Renames (when [name] isn't null), moves from [fromParent] to [toParent] (when both are given), and takes the item out of the trash. */
    suspend fun updateMetadata(id: String, name: String?, fromParent: String?, toParent: String?)

    /** Does nothing when the item is already gone. */
    suspend fun trash(id: String)
}

interface DriveClient : DriveFiles, DriveTree

data class HttpRequest(val method: String, val url: String, val headers: Map<String, String>, val body: ByteArray?)

data class HttpReply(val status: Int, val body: ByteArray)

/**
 * The Drive v3 REST API, called with an access token for [DRIVE_APPDATA_SCOPE] (the hidden `appDataFolder`, by
 * name) and [DRIVE_FILE_SCOPE] (the app's own files in My Drive, by id).
 */
class HttpDriveFiles(
    private val accessToken: String,
    private val send: suspend (HttpRequest) -> HttpReply = ::urlConnectionSend,
) : DriveClient {
    override suspend fun read(name: String): ByteArray? {
        val id = find(name) ?: return null
        return call("GET", "$API/files/$id?alt=media").body
    }

    override suspend fun write(name: String, bytes: ByteArray, mimeType: String) {
        val id = find(name)
        if (id != null) {
            call("PATCH", "$UPLOAD/files/$id?uploadType=media", bytes, mimeType)
            return
        }
        upload(JSONObject().put("name", name).put("parents", JSONArray(listOf("appDataFolder"))), bytes, mimeType)
    }

    override suspend fun rename(from: String, to: String): Boolean {
        val id = find(from) ?: return false
        find(to)?.let { call("DELETE", "$API/files/$it") }
        call("PATCH", "$API/files/$id", JSONObject().put("name", to).toString().toByteArray(), JSON)
        return true
    }

    override suspend fun isLive(id: String): Boolean = try {
        !JSONObject(String(call("GET", "$API/files/$id?fields=trashed").body)).optBoolean("trashed")
    } catch (e: DriveException) {
        if (e.status == 404) false else throw e
    }

    override suspend fun createFolder(name: String, parent: String?): String {
        val metadata = JSONObject()
            .put("name", name)
            .put("mimeType", "application/vnd.google-apps.folder")
            .put("parents", JSONArray(listOf(parent ?: "root")))
        return idOf(call("POST", "$API/files?fields=id", metadata.toString().toByteArray(), JSON))
    }

    override suspend fun createFile(name: String, parent: String, bytes: ByteArray, mimeType: String): String =
        idOf(upload(JSONObject().put("name", name).put("mimeType", mimeType.substringBefore(';')).put("parents", JSONArray(listOf(parent))), bytes, mimeType))

    override suspend fun updateFile(id: String, bytes: ByteArray, mimeType: String) {
        call("PATCH", "$UPLOAD/files/$id?uploadType=media", bytes, mimeType)
    }

    override suspend fun updateMetadata(id: String, name: String?, fromParent: String?, toParent: String?) {
        val move = if (fromParent != null && toParent != null && fromParent != toParent) "&addParents=$toParent&removeParents=$fromParent" else ""
        val metadata = JSONObject().put("trashed", false)
        if (name != null) metadata.put("name", name)
        call("PATCH", "$API/files/$id?fields=id$move", metadata.toString().toByteArray(), JSON)
    }

    override suspend fun trash(id: String) {
        try {
            call("PATCH", "$API/files/$id?fields=id", JSONObject().put("trashed", true).toString().toByteArray(), JSON)
        } catch (e: DriveException) {
            if (e.status != 404) throw e
        }
    }

    private suspend fun upload(metadata: JSONObject, bytes: ByteArray, mimeType: String): HttpReply {
        val boundary = "notes-" + UUID.randomUUID()
        val body = buildString {
            append("--$boundary\r\nContent-Type: $JSON\r\n\r\n")
            append(metadata.toString())
            append("\r\n--$boundary\r\nContent-Type: $mimeType\r\n\r\n")
        }.toByteArray() + bytes + "\r\n--$boundary--\r\n".toByteArray()
        return call("POST", "$UPLOAD/files?uploadType=multipart&fields=id", body, "multipart/related; boundary=$boundary")
    }

    private fun idOf(reply: HttpReply): String = try {
        JSONObject(String(reply.body)).getString("id")
    } catch (e: JSONException) {
        throw IOException("Unexpected reply from Google Drive", e)
    }

    private suspend fun find(name: String): String? {
        val q = URLEncoder.encode("name = '${name.replace("'", "\\'")}' and trashed = false", "UTF-8")
        val reply = call("GET", "$API/files?spaces=appDataFolder&q=$q&fields=files(id)&orderBy=modifiedTime%20desc&pageSize=1")
        return try {
            val files = JSONObject(String(reply.body)).getJSONArray("files")
            if (files.length() == 0) null else files.getJSONObject(0).getString("id")
        } catch (e: JSONException) {
            throw IOException("Unexpected reply from Google Drive", e)
        }
    }

    private suspend fun call(method: String, url: String, body: ByteArray? = null, contentType: String? = null): HttpReply {
        val headers = buildMap {
            put("Authorization", "Bearer $accessToken")
            if (contentType != null) put("Content-Type", contentType)
        }
        val reply = send(HttpRequest(method, url, headers, body))
        if (reply.status !in 200..299) throw DriveException(reply.status)
        return reply
    }

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val JSON = "application/json; charset=UTF-8"
    }
}

private suspend fun urlConnectionSend(request: HttpRequest): HttpReply = withContext(Dispatchers.IO) {
    val connection = URL(request.url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        // HttpURLConnection refuses PATCH; Google APIs take it as a POST with this header instead.
        if (request.method == "PATCH") {
            connection.requestMethod = "POST"
            connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else {
            connection.requestMethod = request.method
        }
        request.headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        if (request.body != null) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(request.body.size)
            connection.outputStream.use { it.write(request.body) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        HttpReply(status, stream?.use { it.readBytes() } ?: ByteArray(0))
    } finally {
        connection.disconnect()
    }
}
